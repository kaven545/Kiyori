/* 独立正确性与性能样本，尚未接入生产生图 worker。 */
/* Internal hardware feasibility sample. No model/production capability claim. */
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "kiyori_hmx.h"
#include "HAP_compute_res.h"
#include "HAP_power.h"
#include "HAP_farf.h"
#include "HAP_perf.h"
#include "qurt_thread.h"
#include "qurt_hvx.h"

int kiyori_hmx_open(const char *uri, remote_handle64 *handle) {
    (void)uri;
    if (!handle) return 2;
    void *context=calloc(1,16);
    if (!context) return 3;
    *handle=(remote_handle64)(uintptr_t)context;
    return 0;
}
int kiyori_hmx_close(remote_handle64 handle) {
    if (!handle) return 2;
    free((void *)(uintptr_t)handle);
    return 0;
}
static int power(void *context,int on) {
    HAP_power_request_t request;
    memset(&request,0,sizeof(request));
    request.type=HAP_power_set_HMX;
    request.hmx.power_up=on;
    return HAP_power_set(context,&request);
}
static inline void read_acc(__fp16 *out) {
    asm volatile("cvt.hf = acc(%0)\n mxmem(%1, %2) = cvt\n"
                 ::"r"(2),"r"(out),"r"(0):"memory");
}
int kiyori_hmx_capabilities(remote_handle64 handle,int32 *output,int outputLen) {
    if (!handle || !output || (outputLen!=1 && outputLen!=5)) return 2;
    unsigned capabilities=0;
    int result=HAP_compute_res_query_capability(HAP_COMPUTE_RES_PREEMPTION_CAPABILITY,&capabilities);
    *output=(int)capabilities;
    if(outputLen==5 && !result) {
        unsigned total=0,available=0;
        compute_res_vtcm_page_t total_layout={0},available_layout={0};
        output[1]=HAP_compute_res_query_VTCM(0,&total,&total_layout,&available,&available_layout);
        output[2]=(int)total;output[3]=(int)available;output[4]=qurt_hvx_get_units();
    }
    return result;
}
int kiyori_hmx_matmul(remote_handle64 handle,const float *left,int leftLen,
                      const float *right,int rightLen,float *output,int outputLen) {
    if (!handle || !left || !right || !output || leftLen!=1024 || rightLen!=1024 || outputLen!=1026) return 0x10002;
    int result=power((void *)(uintptr_t)handle,1);
    if (result) { FARF(ALWAYS,"HMX power error %d",result); return 0x20000|(result&0xffff); }
    unsigned context_id=0;
    int locked=0,stage=3,critical=0;
    unsigned capabilities=0;
    void *backup=0;
    unsigned int *hmx_busy=0;
    compute_res_hmx_mutex_t mutex={0};
    compute_res_attr_t attr;
    if ((result=HAP_compute_res_query_capability(HAP_COMPUTE_RES_PREEMPTION_CAPABILITY,&capabilities))) goto done;
    if ((result=HAP_compute_res_attr_init(&attr))) goto done;
    stage=4;
    if ((result=HAP_compute_res_attr_set_vtcm_param_v2(&attr,65536,65536,0))) goto done;
    stage=5;
    if (!(capabilities&HAP_COMPUTE_RES_AUTONOMOUS_PREEMPTION)) {
        if ((result=HAP_compute_res_attr_set_hmx_param(&attr,1))) goto done;
    }
    if (capabilities&HAP_COMPUTE_RES_AUTONOMOUS_PREEMPTION) {
        backup=memalign(256,65536);
        if (!backup) {result=2;goto done;}
        if ((result=HAP_compute_res_attr_set_vtcm_backup(&attr,backup,65536))) goto done;
        if (capabilities&HAP_COMPUTE_RES_THREADS_FOR_AUTONOMOUS_PREEMPTION) {
            unsigned thread=qurt_thread_get_id();
            if ((result=HAP_compute_res_attr_set_threads(&attr,&thread,1))) goto done;
        }
    }
    stage=6;
    context_id=HAP_compute_res_acquire(&attr,10000);
    if (!context_id) {result=1001;goto done;}
    stage=7;
    void *base=0;
    unsigned actual_vtcm=0;
    if ((result=HAP_compute_res_attr_get_vtcm_ptr_v2(&attr,&base,&actual_vtcm))) goto done;
    if (actual_vtcm<65536) {result=1004;goto done;}
    if (!base || ((uintptr_t)base&255)) {result=1002;goto done;}
    stage=8;
    if (capabilities&HAP_COMPUTE_RES_HMX_LOCK4)
        result=HAP_compute_res_hmx_lock4(context_id,&hmx_busy,10000);
    else if (capabilities&HAP_COMPUTE_RES_AUTONOMOUS_PREEMPTION)
        result=HAP_compute_res_hmx_lock3(context_id,HAP_COMPUTE_RES_HMX_SHARED,&mutex,10000);
    else result=HAP_compute_res_hmx_lock2(context_id,HAP_COMPUTE_RES_HMX_SHARED);
    if (result) goto done;
    locked=1;
    if (capabilities&HAP_COMPUTE_RES_HMX_LOCK4) {
        if (!hmx_busy) {result=1005;goto done;}
        *(volatile unsigned *)hmx_busy=1;
        asm volatile("" ::: "memory");
        critical=1;
    } else if (capabilities&HAP_COMPUTE_RES_AUTONOMOUS_PREEMPTION) {
        if (!mutex.lock || !mutex.unlock || !mutex.mutex) {result=1003;goto done;}
        mutex.lock(mutex.mutex);
        critical=1;
    }
    memset(base,0,16384);
    __fp16 *a=base,*b=(__fp16 *)((char *)base+2048),*c=(__fp16 *)((char *)base+4096);
    uint32_t *scales=(uint32_t *)((char *)base+6144);
    for (int i=0;i<32;i++) scales[i]=0x00003c00;
    for (int r=0;r<32;r++) for (int col=0;col<32;col++) {
        int index=(r/2)*64+col*2+r%2;
        a[index]=(__fp16)left[r*32+col];
        b[index]=(__fp16)right[r*32+col];
    }
    asm volatile("bias = mxmem2(%0)"::"r"(scales):"memory");
    read_acc(c);
    uint64_t start=HAP_perf_get_qtimer_count();
    for (int repeat=0;repeat<64;repeat++) {
        asm volatile("{ activation.hf = mxmem(%0, %1):deep\n weight.hf = mxmem(%2, %3) }\n"
                     ::"r"(a),"r"(2047),"r"(b),"r"(2047):"memory");
        read_acc(c);
    }
    uint64_t ticks=HAP_perf_get_qtimer_count()-start;
    for (int r=0;r<32;r++) for (int col=0;col<32;col++)
        output[r*32+col]=(float)c[(r/2)*64+col*2+r%2];
    output[1024]=(float)HAP_perf_qtimer_count_to_us(ticks);
    output[1025]=64.f;
done:
    if (critical) {
        if (capabilities&HAP_COMPUTE_RES_HMX_LOCK4) {
            asm volatile("" ::: "memory");
            *(volatile unsigned *)hmx_busy=0;
        } else mutex.unlock(mutex.mutex);
    }
    if (locked) {
        int unlocked=(capabilities&HAP_COMPUTE_RES_HMX_LOCK4)
            ? HAP_compute_res_hmx_unlock4(context_id,hmx_busy)
            : (capabilities&HAP_COMPUTE_RES_AUTONOMOUS_PREEMPTION)
            ? HAP_compute_res_hmx_unlock3(context_id,HAP_COMPUTE_RES_HMX_SHARED,&mutex)
            : HAP_compute_res_hmx_unlock2(context_id,HAP_COMPUTE_RES_HMX_SHARED);
        if (!result && unlocked) {result=unlocked;stage=10;}
    }
    if (context_id) HAP_compute_res_release(context_id);
    if (backup) free(backup);
    int power_result=power((void *)(uintptr_t)handle,0);
    if (!result && power_result) { result=power_result;stage=9; }
    if (result) FARF(ALWAYS,"HMX sample error %d",result);
    return result ? (stage<<16)|(result&0xffff) : 0;
}
