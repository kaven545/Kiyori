/* 独立正确性与性能样本，尚未接入生产生图 worker。 */
/* Original bounded noncausal attention prototype. HMX block products, FP32 global merge. */
#include <math.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "kiyori_hmx.h"
#include "HAP_compute_res.h"
#include "HAP_power.h"
#include "HAP_perf.h"
#include "qurt_hvx.h"
#include "qurt_error.h"
#include "qurt_thread.h"
#include "qurt_anysignal.h"

void kiyori_f32_to_f16(__fp16 *,const float *,int);
void kiyori_f16_to_f32(float *,const __fp16 *,int);
void kiyori_normalize_to_f16(__fp16 *,const float *,float,int);
void kiyori_exp_inplace(float *,float,int);
float kiyori_positive_sum(const float *,int);
float kiyori_maximum(const float *,int);
void kiyori_pack_rows(__fp16 *,const __fp16 *,int,int,int);
void kiyori_pack_transpose(__fp16 *,const __fp16 *,int,int);
void kiyori_copy_words(void *,const void *,int);
void kiyori_zero_words(void *,int);
void kiyori_unpack_scores(float *,const float *,int,int);
void kiyori_merge_tile(float *,const float *,int,int,const float *,const float *,int);
void kiyori_merge_factors(float *,float *,const float *,const float *,float *,float *,int,int);
int kiyori_copy_finite(float *,const float *,int);

enum { BR=128, TILE=1024, TILE_BYTES=2048, VTCM_BYTES=1048576, MAX_WORKERS=8 };
static inline void acc_read(__fp16 *out) {
    asm volatile("cvt.hf = acc(%0)\n mxmem(%1, %2) = cvt\n"::"r"(2),"r"(out),"r"(0):"memory");
}
static void dot(__fp16 *out,const __fp16 *left,const __fp16 *right,int tiles,
                const uint32_t *scales,unsigned *busy) {
    *(volatile unsigned *)busy=1;
    asm volatile("" ::: "memory");
    asm volatile("bias = mxmem2(%0)"::"r"(scales):"memory");
    acc_read(out);
    unsigned limit=tiles*TILE_BYTES-1;
    asm volatile("{ activation.hf = mxmem(%0, %1):deep\n weight.hf = mxmem(%2, %3) }\n"
                 ::"r"(left),"r"(limit),"r"(right),"r"(limit):"memory");
    acc_read(out);
    asm volatile("" ::: "memory");
    *(volatile unsigned *)busy=0;
}
static int hmx_power(void *context,int on) {
    HAP_power_request_t request={0};
    if (on) {
        request.type=HAP_power_set_DCVS_v3;
        request.dcvs_v3.set_dcvs_enable=1;
        request.dcvs_v3.dcvs_enable=1;
        request.dcvs_v3.dcvs_option=HAP_DCVS_V2_ADJUST_UP_DOWN;
        request.dcvs_v3.set_core_params=1;
        request.dcvs_v3.core_params.min_corner=HAP_DCVS_VCORNER_SVS;
        request.dcvs_v3.core_params.max_corner=HAP_DCVS_VCORNER_NOM;
        request.dcvs_v3.core_params.target_corner=HAP_DCVS_VCORNER_NOM;
        request.dcvs_v3.set_bus_params=1;
        request.dcvs_v3.bus_params.min_corner=HAP_DCVS_VCORNER_SVS;
        request.dcvs_v3.bus_params.max_corner=HAP_DCVS_VCORNER_NOM;
        request.dcvs_v3.bus_params.target_corner=HAP_DCVS_VCORNER_NOM;
        int vote_error=HAP_power_set(context,&request);
        if (vote_error) return vote_error;
        memset(&request,0,sizeof(request));
        request.type=HAP_power_set_HVX;
        request.hvx.power_up=1;
        int error=HAP_power_set(context,&request);
        if (error) return error;
    }
    memset(&request,0,sizeof(request));
    request.type=HAP_power_set_HMX;
    request.hmx.power_up=on;
    int result=HAP_power_set(context,&request);
    if (!on || result) {
        memset(&request,0,sizeof(request));
        request.type=HAP_power_set_HVX;
        request.hvx.power_up=0;
        int error=HAP_power_set(context,&request);
        if (!result) result=error;
        memset(&request,0,sizeof(request));
        request.type=HAP_power_set_DCVS_v3;
        request.dcvs_v3.set_dcvs_enable=1;
        request.dcvs_v3.dcvs_enable=0;
        error=HAP_power_set(context,&request);
        if (!result) result=error;
    }
    return result;
}

typedef struct {
    const float *query,*key,*value;
    float *output;
    int queries,keys,heads,dimension,result;
    volatile int done;
    void *base;
    unsigned index;
    qurt_anysignal_t *requests;
    qurt_anysignal_t response;
    struct {
        __fp16 *output;
        const __fp16 *left,*right;
        const uint32_t *scales;
        int groups,columns,reduction;
    } batch;
    float statistics[14];
} attention_job;

static void submit_batch(attention_job *job,__fp16 *output,const __fp16 *left,const __fp16 *right,
                         const uint32_t *scales,int groups,int columns,int reduction) {
    job->batch.output=output;job->batch.left=left;job->batch.right=right;job->batch.scales=scales;
    job->batch.groups=groups;job->batch.columns=columns;job->batch.reduction=reduction;
    asm volatile("" ::: "memory");
    qurt_anysignal_set(job->requests,1u<<job->index);
    qurt_anysignal_wait(&job->response,1u);
    qurt_anysignal_clear(&job->response,1u);
    asm volatile("" ::: "memory");
}

static int compute_attention(attention_job *job) {
    int q=job->queries,n=job->keys,h=job->heads,d=job->dimension;
    const int BC=d==128?512:128;
    const float *query=job->query,*key=job->key,*value=job->value;
    float *output=job->output;
    void *base=job->base;
    unsigned actual=VTCM_BYTES;
    int result=0,phase=7;
    __fp16 *all_k=0,*all_v=0,*linear=0;
    int dt=d/32,kt=(n+31)/32,bt=BC/32;
    size_t kv_bytes=(size_t)kt*dt*TILE_BYTES;
    all_k=memalign(256,kv_bytes);
    all_v=memalign(256,kv_bytes);
    linear=memalign(256,(size_t)(n>BR?n:BR)*d*2);
    phase=7;
    if (!all_k || !all_v || !linear) {result=2;goto done;}
    char *cursor=base;
    __fp16 *qt=(__fp16 *)cursor;cursor+=BR*d*2;
    __fp16 *kb=(__fp16 *)cursor;cursor+=BC*d*2;
    __fp16 *vb=(__fp16 *)cursor;cursor+=BC*d*2;
    __fp16 *pt=(__fp16 *)cursor;cursor+=BR*BC*2;
    float *scores=(float *)cursor;cursor+=BR*BC*4;
    float *merged=(float *)cursor;cursor+=BR*d*4;
    __fp16 *qk_output=(__fp16 *)cursor;cursor+=BR*BC*2;
    /* QK tiles are fully decoded before probabilities are produced. */
    __fp16 *probability=qk_output;
    __fp16 *pv_output=(__fp16 *)cursor;cursor+=BR*d*2;
    uint32_t *identity=(uint32_t *)cursor;cursor+=256;
    uint32_t *qk_scale=(uint32_t *)cursor;cursor+=256;
    if (cursor>(char *)base+actual) {result=14;goto done;}
    memset(identity,0,256);
    memset(qk_scale,0,256);
    __fp16 scale=(__fp16)(1.f/sqrtf((float)d));
    uint16_t scale_bits;
    memcpy(&scale_bits,&scale,2);
    for (int i=0;i<32;i++) {identity[i]=0x00003c00;qk_scale[i]=scale_bits;}
    uint64_t started=HAP_perf_get_qtimer_count(),packing_ticks=0,compute_ticks=0;
    uint64_t qk_ticks=0,pv_ticks=0,soft_ticks=0,copy_ticks=0,stage_start=0;
    uint64_t maximum_ticks=0,exp_ticks=0,sum_ticks=0,normal_ticks=0,operation_start=0;
    float temp_float[TILE] __attribute__((aligned(128)));
    for (int head=0;head<h;head++) {
        uint64_t pack_start=HAP_perf_get_qtimer_count();
        kiyori_f32_to_f16(linear,key+(size_t)head*n*d,n*d);
        /* K transpose: column-major tiles; V: column-major reduction tiles. */
        kiyori_pack_transpose(all_k,linear,n,d);
        kiyori_f32_to_f16(linear,value+(size_t)head*n*d,n*d);
        for (int sample=0;sample<(n*d<128?n*d:128);sample++) {
            __fp16 scalar=(__fp16)value[(size_t)head*n*d+sample];
            if (memcmp(linear+sample,&scalar,2)) {
                uint16_t a,b;memcpy(&a,linear+sample,2);memcpy(&b,&scalar,2);
                output[0]=(float)a;output[1]=(float)b;output[2]=(float)sample;
                result=14;phase=13;goto done;
            }
        }
        kiyori_pack_rows(all_v,linear,n,d,1);
        packing_ticks+=HAP_perf_get_qtimer_count()-pack_start;
        uint64_t compute_start=HAP_perf_get_qtimer_count();
        for (int q0=0;q0<q;q0+=BR) {
            int qr=q-q0<BR?q-q0:BR;
            kiyori_f32_to_f16(linear,query+((size_t)head*q+q0)*d,qr*d);
            kiyori_pack_rows(qt,linear,qr,d,0);
            float global_m[BR] __attribute__((aligned(128))),global_l[BR] __attribute__((aligned(128)));
            for (int k0=0;k0<n;k0+=BC) {
                int kr=n-k0<BC?n-k0:BC;
                int block_tiles=(kr+31)/32;
                stage_start=HAP_perf_get_qtimer_count();
                if (block_tiles<bt) {
                    kiyori_zero_words(kb,BC*d*2);
                    kiyori_zero_words(vb,BC*d*2);
                }
                kiyori_copy_words(kb,all_k+(size_t)(k0/32)*dt*TILE,block_tiles*dt*TILE_BYTES);
                for (int col=0;col<dt;col++)
                    kiyori_copy_words(vb+(size_t)col*bt*TILE,all_v+((size_t)col*kt+k0/32)*TILE,block_tiles*TILE_BYTES);
                copy_ticks+=HAP_perf_get_qtimer_count()-stage_start;
                stage_start=HAP_perf_get_qtimer_count();
                submit_batch(job,qk_output,qt,kb,qk_scale,(qr+31)/32,block_tiles,dt);
                for (int group=0;group<(qr+31)/32;group++) for (int col=0;col<block_tiles;col++) {
                    kiyori_f16_to_f32(temp_float,qk_output+(group*block_tiles+col)*TILE,TILE);
                    int valid_rows=qr-group*32<32?qr-group*32:32;
                    kiyori_unpack_scores(scores+group*32*BC+col*32,temp_float,valid_rows,BC);
                }
                qk_ticks+=HAP_perf_get_qtimer_count()-stage_start;
                stage_start=HAP_perf_get_qtimer_count();
                float mix[BR] __attribute__((aligned(128))),keep[BR] __attribute__((aligned(128)));
                float block_m[BR] __attribute__((aligned(128))),block_l[BR] __attribute__((aligned(128)));
                if (kr<BC) kiyori_zero_words(probability,BR*BC*2);
                for (int row=0;row<qr;row++) {
                    operation_start=HAP_perf_get_qtimer_count();
                    float m=kiyori_maximum(scores+row*BC,kr);
                    maximum_ticks+=HAP_perf_get_qtimer_count()-operation_start;
                    operation_start=HAP_perf_get_qtimer_count();
                    kiyori_exp_inplace(scores+row*BC,m,kr);
                    exp_ticks+=HAP_perf_get_qtimer_count()-operation_start;
                    operation_start=HAP_perf_get_qtimer_count();
                    float l=kiyori_positive_sum(scores+row*BC,kr);
                    sum_ticks+=HAP_perf_get_qtimer_count()-operation_start;
                    if (!__builtin_isfinite(m) || !__builtin_isfinite(l) || l<=0.f) {result=14;phase=8;goto done;}
                    __fp16 *row_half=probability+row*BC;
                    operation_start=HAP_perf_get_qtimer_count();
                    kiyori_normalize_to_f16(row_half,scores+row*BC,l,kr);
                    normal_ticks+=HAP_perf_get_qtimer_count()-operation_start;
                    uint16_t first_half;memcpy(&first_half,row_half,2);
                    if (scores[row*BC]>l*1e-3f && !(first_half&0x7fff)) {result=14;phase=14;goto done;}
                    block_m[row]=m;block_l[row]=l;
                }
                kiyori_merge_factors(global_m,global_l,block_m,block_l,keep,mix,qr,k0==0);
                kiyori_pack_rows(pt,probability,qr,BC,0);
                soft_ticks+=HAP_perf_get_qtimer_count()-stage_start;
                stage_start=HAP_perf_get_qtimer_count();
                submit_batch(job,pv_output,pt,vb,identity,(qr+31)/32,dt,bt);
                for (int group=0;group<(qr+31)/32;group++) for (int col=0;col<dt;col++) {
                    kiyori_f16_to_f32(temp_float,pv_output+(group*dt+col)*TILE,TILE);
                    int valid_rows=qr-group*32<32?qr-group*32:32;
                    kiyori_merge_tile(merged+group*32*d+col*32,temp_float,valid_rows,d,keep+group*32,mix+group*32,k0==0);
                }
                pv_ticks+=HAP_perf_get_qtimer_count()-stage_start;
            }
            result=kiyori_copy_finite(output+((size_t)head*q+q0)*d,merged,qr*d);
            if(result) {phase=8;goto done;}
        }
        compute_ticks+=HAP_perf_get_qtimer_count()-compute_start;
    }
    job->statistics[0]=(float)HAP_perf_qtimer_count_to_us(HAP_perf_get_qtimer_count()-started);
    job->statistics[1]=1.f;
    job->statistics[2]=(float)HAP_perf_qtimer_count_to_us(packing_ticks);
    job->statistics[3]=(float)HAP_perf_qtimer_count_to_us(compute_ticks);
    job->statistics[4]=(float)(cursor-(char *)base);
    job->statistics[5]=(float)BR;
    job->statistics[6]=(float)HAP_perf_qtimer_count_to_us(qk_ticks);
    job->statistics[7]=(float)HAP_perf_qtimer_count_to_us(soft_ticks);
    job->statistics[8]=(float)HAP_perf_qtimer_count_to_us(pv_ticks);
    job->statistics[9]=(float)HAP_perf_qtimer_count_to_us(copy_ticks);
    job->statistics[10]=(float)HAP_perf_qtimer_count_to_us(maximum_ticks);
    job->statistics[11]=(float)HAP_perf_qtimer_count_to_us(exp_ticks);
    job->statistics[12]=(float)HAP_perf_qtimer_count_to_us(sum_ticks);
    job->statistics[13]=(float)HAP_perf_qtimer_count_to_us(normal_ticks);
done:
    free(all_k);free(all_v);free(linear);
    return result?(phase<<16)|(result&0xffff):0;
}

static void attention_worker(void *opaque) {
    attention_job *job=opaque;
    int error=qurt_hvx_lock(QURT_HVX_MODE_128B);
    if(error) job->result=0x40000|(error&0xffff);
    else {
        job->result=compute_attention(job);
        error=qurt_hvx_unlock();
        if(!job->result && error) job->result=0xc0000|(error&0xffff);
    }
    asm volatile("" ::: "memory");
    job->done=1;
    qurt_anysignal_set(job->requests,1u<<(16+job->index));
    qurt_thread_exit(0);
}

int kiyori_hmx_attention(remote_handle64 handle,const float *query,int queryLen,
                         const float *key,int keyLen,const float *value,int valueLen,
                         int32 queries,int32 keys,int32 heads,int32 dimension,float *output,int outputLen) {
    if(!handle || !query || !key || !value || !output || queries<1 || queries>65536 ||
       keys<1 || keys>65536 || heads<1 || heads>16 || (dimension!=128 && dimension!=384)) return 0x1000e;
    int q=(int)queries,n=(int)keys,h=(int)heads,d=(int)dimension;
    if(queryLen!=q*h*d || keyLen!=n*h*d || valueLen!=keyLen || outputLen!=queryLen+14) return 0x1000e;
    int workers=h>=8?8:h>=4?4:h>=2?2:1;
    int phase=2,result=0,locked=0,mutex_ready=0,created=0,responses=0;
    unsigned capability=0,id=0,*busy=0,actual=0;
    void *base=0,*backup=0,*stacks[MAX_WORKERS]={0};
    qurt_thread_t threads[MAX_WORKERS]={0};
    attention_job jobs[MAX_WORKERS]={0};
    qurt_anysignal_t requests;
    compute_res_attr_t attr;
    result=HAP_compute_res_query_capability(HAP_COMPUTE_RES_PREEMPTION_CAPABILITY,&capability);
    if(result) return 0x20000|(result&0xffff);
    if(!(capability&HAP_COMPUTE_RES_HMX_LOCK4)) return 0x20014;
    result=hmx_power((void *)(uintptr_t)handle,1);
    if(result) {
        hmx_power((void *)(uintptr_t)handle,0);
        return 0x30000|(result&0xffff);
    }
    phase=4;
    if((result=HAP_compute_res_attr_init(&attr))) goto done;
    unsigned bytes=workers*VTCM_BYTES;
    if((result=HAP_compute_res_attr_set_vtcm_param_v2(&attr,bytes,bytes,0))) goto done;
    backup=memalign(256,bytes);
    if(!backup) {result=2;goto done;}
    if((result=HAP_compute_res_attr_set_vtcm_backup(&attr,backup,bytes))) goto done;
    phase=5;
    id=HAP_compute_res_acquire(&attr,10000);
    if(!id) {result=2;goto done;}
    if((result=HAP_compute_res_attr_get_vtcm_ptr_v2(&attr,&base,&actual))) goto done;
    if(!base || ((uintptr_t)base&255) || actual<bytes) {result=14;goto done;}
    phase=6;
    if((result=HAP_compute_res_hmx_lock4(id,&busy,10000))) goto done;
    locked=1;
    if(!busy) {result=14;goto done;}
    qurt_anysignal_init(&requests);mutex_ready=1;
    uint64_t started=HAP_perf_get_qtimer_count();
    for(int index=0;index<workers;index++) {
        int begin=h*index/workers,end=h*(index+1)/workers;
        attention_job *job=jobs+index;
        job->query=query+(size_t)begin*q*d;job->key=key+(size_t)begin*n*d;job->value=value+(size_t)begin*n*d;
        job->output=output+(size_t)begin*q*d;
        job->queries=q;job->keys=n;job->heads=end-begin;job->dimension=d;
        job->base=(char *)base+index*VTCM_BYTES;job->index=index;job->requests=&requests;
        qurt_anysignal_init(&job->response);
        responses++;
        stacks[index]=memalign(128,65536);
        if(!stacks[index]) {result=2;phase=16;break;}
        qurt_thread_attr_t thread_attr;
        qurt_thread_attr_init(&thread_attr);
        qurt_thread_attr_set_name(&thread_attr,"kiyori-attn");
        qurt_thread_attr_set_stack_addr(&thread_attr,stacks[index]);
        qurt_thread_attr_set_stack_size(&thread_attr,65536);
        qurt_thread_attr_set_priority(&thread_attr,qurt_thread_get_priority(qurt_thread_get_id()));
        int error=qurt_thread_create(threads+index,&thread_attr,attention_worker,job);
        if(error) {result=error;phase=16;break;}
        created++;
    }
    int completed=0;
    unsigned mask=((1u<<created)-1u);
    mask|=mask<<16;
    while(completed<created) {
        unsigned pending=qurt_anysignal_wait(&requests,mask)&mask;
        qurt_anysignal_clear(&requests,pending);
        asm volatile("" ::: "memory");
        for(int index=0;index<created;index++) {
            if(pending&(1u<<index)) {
                attention_job *job=jobs+index;
                for(int group=0;group<job->batch.groups;group++) for(int col=0;col<job->batch.columns;col++) {
                    dot(job->batch.output+(group*job->batch.columns+col)*TILE,
                        job->batch.left+(size_t)group*job->batch.reduction*TILE,
                        job->batch.right+(size_t)col*job->batch.reduction*TILE,
                        job->batch.reduction,job->batch.scales,busy);
                }
                asm volatile("" ::: "memory");
                qurt_anysignal_set(&job->response,1u);
            }
            if(pending&(1u<<(16+index))) completed++;
        }
    }
    for(int index=0;index<created;index++) {
        int thread_status=0,error=qurt_thread_join(threads[index],&thread_status);
        if(error==QURT_ENOTHREAD && jobs[index].done) error=0;
        if(!result && error) {result=error;phase=17;}
        if(!result && thread_status) {result=thread_status;phase=17;}
        if(!result && jobs[index].result) {
            result=jobs[index].result;phase=18;
            output[0]=(float)result;output[1]=(float)index;output[2]=(float)created;
        }
    }
    if(!result) {
        output[queryLen]=(float)HAP_perf_qtimer_count_to_us(HAP_perf_get_qtimer_count()-started);
        output[queryLen+1]=1.f;
        for(int stat=2;stat<14;stat++) {
            float total=0.f;
            for(int index=0;index<workers;index++) total+=jobs[index].statistics[stat];
            output[queryLen+stat]=total;
        }
        output[queryLen+5]=(float)workers;
    }
done:
    if(mutex_ready) {
        qurt_anysignal_destroy(&requests);
        for(int index=0;index<responses;index++) qurt_anysignal_destroy(&jobs[index].response);
    }
    for(int index=0;index<MAX_WORKERS;index++) free(stacks[index]);
    if(locked) {
        int error=HAP_compute_res_hmx_unlock4(id,busy);
        if(!result && error) {result=error;phase=9;}
    }
    if(id) {
        int error=HAP_compute_res_release(id);
        if(!result && error) {result=error;phase=10;}
    }
    free(backup);
    int error=hmx_power((void *)(uintptr_t)handle,0);
    if(!result && error) {result=error;phase=11;}
    return result?(phase<<16)|(result&0xffff):0;
}
