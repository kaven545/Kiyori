/* 独立正确性与性能样本，尚未接入生产生图 worker。 */
#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include "kiyori_hmx.h"
#include "remote.h"

static int read_raw(const char *path,float *data,size_t count) {
    FILE *f=fopen(path,"rb");
    if (!f) return 1;
    int ok=fread(data,4,count,f)==count && fgetc(f)==EOF;
    fclose(f);
    return !ok;
}
int main(int argc,char **argv) {
    if (argc!=9) return 2;
    long dims[4];
    for (int i=0;i<4;i++) {
        char *end=0;
        errno=0;dims[i]=strtol(argv[i+5],&end,10);
        if (errno || !end || *end || dims[i]<1 || dims[i]>65536) return 2;
    }
    long q=dims[0],k=dims[1],h=dims[2],d=dims[3];
    if (h>16 || (d!=128 && d!=384)) return 2;
    size_t nq=q*h*d,nk=k*h*d;
    if (nq>64*1024*1024 || nk>64*1024*1024) return 2;
    float *query=malloc(nq*4),*key=malloc(nk*4),*value=malloc(nk*4),*output=calloc(nq+14,4);
    int status=3;
    remote_handle64 handle=0;
    if (!query || !key || !value || !output) goto done;
    if (read_raw(argv[1],query,nq) || read_raw(argv[2],key,nk) || read_raw(argv[3],value,nk)) goto done;
    struct remote_rpc_control_unsigned_module setting={0};setting.domain=3;setting.enable=1;
    int result=remote_session_control(DSPRPC_CONTROL_UNSIGNED_MODULE,&setting,sizeof(setting));
    if (result) {fprintf(stderr,"unsigned: %d\n",result);status=4;goto done;}
    result=kiyori_hmx_open(kiyori_hmx_URI"&_dom=cdsp",&handle);
    if (result) {fprintf(stderr,"open: %d\n",result);status=5;goto done;}
    int32 capabilities[5]={0};
    result=kiyori_hmx_capabilities(handle,capabilities,5);
    fprintf(stderr,"CRM capabilities result %d flags %u vtcm_query %d total %d available %d hvx_units %x\n",result,(unsigned)capabilities[0],capabilities[1],capabilities[2],capabilities[3],capabilities[4]);
    if (result) {status=6;goto done;}
    for (int repeat=0;repeat<3;repeat++) {
        result=kiyori_hmx_attention(handle,query,(int)nq,key,(int)nk,value,(int)nk,
                                   (int32)q,(int32)k,(int32)h,(int32)d,output,(int)nq+14);
        if (result) {fprintf(stderr,"attention: %d diagnostic %.0f %.0f %.0f\n",result,output[0],output[1],output[2]);status=7;goto done;}
        printf("iteration %d kernel_us %.0f\n",repeat,output[nq]);
        printf("packing_us %.0f compute_us %.0f vtcm_bytes %.0f workers %.0f\n",output[nq+2],output[nq+3],output[nq+4],output[nq+5]);
        printf("qk_us %.0f soft_us %.0f pv_us %.0f copy_us %.0f\n",output[nq+6],output[nq+7],output[nq+8],output[nq+9]);
        printf("maximum_us %.0f exp_us %.0f sum_us %.0f normalize_us %.0f\n",output[nq+10],output[nq+11],output[nq+12],output[nq+13]);
    }
    FILE *file=fopen(argv[4],"wb");
    if (!file) {status=8;goto done;}
    int ok=fwrite(output,4,nq+14,file)==nq+14;
    if (fclose(file)) ok=0;
    status=ok?0:9;
done:
    if (handle) {
        int error=kiyori_hmx_close(handle);
        if (error && !status) status=10;
    }
    free(query);free(key);free(value);free(output);
    if (!status) puts("complete");
    return status;
}
