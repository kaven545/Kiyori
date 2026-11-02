/* QAIC stub的有界C入口。厂商生成头/源与SDK仍由私有构建目录提供。 */
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "kiyori_hmx.h"
#include "remote.h"

#define EXPORTED __attribute__((visibility("default")))

typedef struct {
    remote_handle64 rpc;
    int domain;
} attention_client;

static int close_session(int domain) {
    struct remote_rpc_session_close session={0};
    session.domain=domain;
    return remote_session_control(FASTRPC_SESSION_CLOSE,&session,sizeof(session));
}

EXPORTED int kiyori_attention_client_open(uint64_t *result) {
    if (!result) return 14;
    *result=0;
    attention_client *client=calloc(1,sizeof(*client));
    if (!client) return 2;
    // QNN使用默认session 0。注意力必须拥有独立PD，不能与QNN的待处理RPC共用会话。
    // 使用SDK返回的effective domain，不假设session 1可用，也绝不关闭默认/全部会话。
    remote_rpc_reserve_new_session_t session={0};
    session.domain_name="cdsp";session.domain_name_len=4;
    session.session_name="kiyori-attention";session.session_name_len=16;
    int error=remote_session_control(FASTRPC_RESERVE_NEW_SESSION,&session,sizeof(session));
    if (error) {free(client);return error;}
    client->domain=(int)session.effective_domain_id;
    struct remote_rpc_control_unsigned_module setting={0};
    setting.domain=client->domain;setting.enable=1;
    error=remote_session_control(DSPRPC_CONTROL_UNSIGNED_MODULE,&setting,sizeof(setting));
    char uri[sizeof(kiyori_hmx_URI)+64];
    if (!error) {
        remote_rpc_get_uri_t request={0};
        request.domain_name="cdsp";request.domain_name_len=4;request.session_id=session.session_id;
        request.module_uri=kiyori_hmx_URI;request.module_uri_len=(uint32_t)strlen(kiyori_hmx_URI);
        request.uri=uri;request.uri_len=sizeof(uri);
        error=remote_session_control(FASTRPC_GET_URI,&request,sizeof(request));
    }
    if (!error) error=kiyori_hmx_open(uri,&client->rpc);
    if (!error && !client->rpc) error=14;
    if (error) {
        if (client->rpc) kiyori_hmx_close(client->rpc);
        else close_session(client->domain);
        free(client);
        return error;
    }
    *result=(uint64_t)(uintptr_t)client;
    return 0;
}

EXPORTED int kiyori_attention_client_close(uint64_t handle) {
    if (!handle) return 14;
    attention_client *client=(attention_client *)(uintptr_t)handle;
    // 最后一个remote_handle64由FastRPC自动销毁其会话并解除预留。
    // 成功返回后再发SESSION_CLOSE会二次关闭，造成整次成图在complete前被误判失败。
    // 仅尚未获得RPC句柄的初始化失败路径需要显式关闭预留会话。
    int error=kiyori_hmx_close(client->rpc);
    free(client);
    return error;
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
    attention_client *client=(attention_client *)(uintptr_t)handle;
    return kiyori_hmx_attention(client->rpc,query,qcount,key,kcount,value,kcount,
                                queries,keys,heads,dimension,output,output_length);
}
