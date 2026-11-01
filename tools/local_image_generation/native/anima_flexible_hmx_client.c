/* QAIC stub的有界C入口。厂商生成头/源与SDK仍由私有构建目录提供。 */
#include <stdint.h>
#include "kiyori_hmx.h"
#include "remote.h"

#define EXPORTED __attribute__((visibility("default")))

EXPORTED int kiyori_attention_client_open(uint64_t *result) {
    if (!result) return 14;
    *result=0;
    struct remote_rpc_control_unsigned_module setting={0};
    setting.domain=3;setting.enable=1;
    int error=remote_session_control(DSPRPC_CONTROL_UNSIGNED_MODULE,&setting,sizeof(setting));
    if (error) return error;
    remote_handle64 handle=0;
    error=kiyori_hmx_open(kiyori_hmx_URI"&_dom=cdsp",&handle);
    if (!error) *result=(uint64_t)handle;
    return error;
}

EXPORTED int kiyori_attention_client_close(uint64_t handle) {
    return handle?kiyori_hmx_close((remote_handle64)handle):14;
}

EXPORTED int kiyori_attention_client_run(uint64_t handle,const float *query,const float *key,
                                         const float *value,int queries,int keys,int heads,int dimension,
                                         float *output,int output_length) {
    if (!handle || !query || !key || !value || !output || queries<1 || keys<1 || heads<1 || heads>16 ||
        (dimension!=128 && dimension!=384) ||
        (dimension==128 && (queries>16384 || keys>16384)) ||
        (dimension==384 && (heads!=1 || queries>65536 || keys>65536))) return 14;
    int qcount=queries*heads*dimension,kcount=keys*heads*dimension;
    if (output_length!=qcount+14) return 14;
    return kiyori_hmx_attention((remote_handle64)handle,query,qcount,key,kcount,value,kcount,
                                queries,keys,heads,dimension,output,output_length);
}
