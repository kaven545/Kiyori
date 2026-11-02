/* 生产C client + 实际SDK/QAIC头；只替换厂商RPC调用，不能证明手机驱动行为。 */
#include <assert.h>
#include <stdio.h>
#include "anima_flexible_hmx_client.c"

static int fail_stage, reserved, rpc_opened, closes, runs, automatic_releases;
static const int busy=(int)0x80000583u;

int remote_session_control(uint32_t request, void *data, uint32_t size) {
    if (request==FASTRPC_RESERVE_NEW_SESSION) {
        assert(size==sizeof(remote_rpc_reserve_new_session_t) && !reserved);
        remote_rpc_reserve_new_session_t *s=data;
        assert(!strcmp(s->domain_name,"cdsp") && s->domain_name_len==4);
        assert(strlen(s->session_name)==s->session_name_len);
        if (fail_stage==1) return 101;
        // 故意返回非第一预留会话，检验client使用返回值而非硬编码session/domain。
        s->session_id=2;s->effective_domain_id=11;reserved=1;return 0;
    }
    assert(reserved);
    if (request==DSPRPC_CONTROL_UNSIGNED_MODULE) {
        assert(size==sizeof(struct remote_rpc_control_unsigned_module));
        struct remote_rpc_control_unsigned_module *s=data;
        assert(s->domain==11 && s->enable==1);
        return fail_stage==2?102:fail_stage==8?108:0;
    }
    if (request==FASTRPC_GET_URI) {
        assert(size==sizeof(remote_rpc_get_uri_t));
        remote_rpc_get_uri_t *s=data;
        assert(s->session_id==2 && !strcmp(s->domain_name,"cdsp"));
        assert(s->module_uri_len==strlen(kiyori_hmx_URI));
        if (fail_stage==3) return 103;
        assert(snprintf(s->uri,s->uri_len,"%s&_dom=cdsp&_session=2",s->module_uri)<(int)s->uri_len);
        return 0;
    }
    assert(request==FASTRPC_SESSION_CLOSE && size==sizeof(struct remote_rpc_session_close));
    assert(((struct remote_rpc_session_close *)data)->domain==11 && !rpc_opened);
    reserved=0;closes++;
    return fail_stage==8?208:0;
}
int kiyori_hmx_open(const char *uri, remote_handle64 *handle) {
    assert(reserved && !rpc_opened && strstr(uri,"&_session=2"));
    if (fail_stage==4) return 104;
    if (fail_stage==5) return 0;
    rpc_opened=1;*handle=91;return fail_stage==9?109:0;
}
int kiyori_hmx_close(remote_handle64 handle) {
    assert(handle==91 && rpc_opened);rpc_opened=0;
    // 与SDK实现一致：最后句柄关闭会自动domain_deinit，后续SESSION_CLOSE必须被测试拒绝。
    reserved=0;automatic_releases++;
    return fail_stage==7?107:0;
}
int kiyori_hmx_attention(remote_handle64 handle,const float *query,int query_len,
    const float *key,int key_len,const float *value,int value_len,int32 queries,int32 keys,
    int32 heads,int32 dimension,float *output,int output_len) {
    (void)query;(void)key;(void)value;
    // 模拟QNN的默认PD仍有待处理任务：只有独立预留会话可以进入本实现。
    if (handle!=91 || !reserved || !rpc_opened) return busy;
    assert(query_len==queries*heads*dimension && key_len==keys*heads*dimension && value_len==key_len);
    assert(output_len==query_len+14);runs++;
    if (fail_stage==6) return busy;
    memset(output,0,(size_t)output_len*sizeof(float));output[query_len+1]=1.f;
    return 0;
}
int main(void) {
    float data[128]={0},out[142]={0};
    assert(kiyori_hmx_attention(0,data,128,data,128,data,128,1,1,1,128,out,142)==busy);
    assert(kiyori_attention_client_open(NULL)==14);
    assert(kiyori_attention_client_close(0)==14);
    for (int stage=0;stage<=9;stage++) {
        fail_stage=stage;closes=0;runs=0;automatic_releases=0;
        uint64_t handle=123;
        int result=kiyori_attention_client_open(&handle);
        if ((stage>=1 && stage<=5) || stage==8 || stage==9) {
            assert(result==(stage==5?14:100+stage));assert(!handle && !reserved && !rpc_opened);
            assert(closes==(stage==1 || stage==9?0:1));
            assert(automatic_releases==(stage==9?1:0));continue;
        }
        assert(!result && handle && reserved && rpc_opened);
        assert(kiyori_attention_client_run(handle,data,data,data,1,1,1,128,out,141)==14 && !runs);
        result=kiyori_attention_client_run(handle,data,data,data,1,1,1,128,out,142);
        assert(result==(stage==6?busy:0) && runs==1); // 不重试不吞掉忙状态。
        assert(kiyori_attention_client_close(handle)==(stage==7?107:0));
        assert(!reserved && !rpc_opened && closes==0 && automatic_releases==1);
    }
    fail_stage=0;
    for (int i=0;i<128;i++) {
        uint64_t handle=0;assert(!kiyori_attention_client_open(&handle));
        assert(!kiyori_attention_client_close(handle));assert(!reserved && !rpc_opened);
    }
    puts("Production HMX client: isolated session, original busy status, no retry and all cleanup paths PASS");
    return 0;
}
