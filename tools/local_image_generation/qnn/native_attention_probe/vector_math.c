/* 独立正确性与性能样本，尚未接入生产生图 worker。 */
/* Own portable loops, lowered by the pinned compiler to HVX. */
#include <math.h>
#include <stdint.h>
#include <string.h>
#include <hexagon_types.h>
#include <hvx_hexagon_protos.h>

void kiyori_f32_to_f16(__fp16 *restrict dst,const float *restrict src,int count) {
#pragma clang loop vectorize(enable)
    for (int i=0;i<count;i++) dst[i]=(__fp16)src[i];
}
void kiyori_f16_to_f32(float *restrict dst,const __fp16 *restrict src,int count) {
#pragma clang loop vectorize(enable)
    for (int i=0;i<count;i++) dst[i]=(float)src[i];
}
void kiyori_normalize_to_f16(__fp16 *restrict dst,const float *restrict src,float length,int count) {
    float inverse=1.f/length;
#pragma clang loop vectorize(enable)
    for (int i=0;i<count;i++) dst[i]=(__fp16)(src[i]*inverse);
}
void kiyori_exp_inplace(float *array,float maximum,int count) {
    int i=0;
#pragma clang loop vectorize(enable)
    for (;i<count;i++) {
        float x=array[i]-maximum;
        int valid=__builtin_isfinite(x) && x<=0.f;
        float bounded=__builtin_fmaxf(-87.f,__builtin_fminf(x,0.f));
        /* Bounded range permits exact integer extraction from a rounded FP32 bias.
           Avoid scalarized IEEE float-to-int conversions on this pinned compiler. */
        float biased=bounded*1.4426950408889634f+12582912.f;
        uint32_t rounded_bits;memcpy(&rounded_bits,&biased,4);
        float integer_value=biased-12582912.f;
        float r=bounded-integer_value*0.6931471805599453f;
        /* Keep coefficients constant: a variable divide scalarizes every HVX lane. */
        float p=1.f+r*(1.f+r*(.5f+r*(1.f/6.f+r*(1.f/24.f+r*(1.f/120.f+r*(1.f/720.f+r*(1.f/5040.f)))))));
        uint32_t bits=(rounded_bits-0x4b400000u+127u)<<23;
        float two_n;
        memcpy(&two_n,&bits,4);
        array[i]=!valid?NAN:x < -87.f?0.f:p*two_n;
    }
}
float kiyori_positive_sum(const float *array,int count) {
    typedef float floats __attribute__((vector_size(128)));
    floats sum={0};
    int i=0;
    for(;i+32<=count;i+=32) sum+=*(const floats *)(array+i);
    for(int bytes=64;bytes>=4;bytes/=2) sum+=(floats)Q6_V_vror_VR((HVX_Vector)sum,bytes);
    float result=sum[0];
    for(;i<count;i++) result+=array[i];
    return result;
}
float kiyori_maximum(const float *array,int count) {
    typedef uint32_t words __attribute__((vector_size(128)));
    words maximum={0},invalid={0};
    int i=0;
    for(;i+32<=count;i+=32) {
        words bits=*(const words *)(array+i);
        words sign=0u-(bits>>31);
        words ordered=bits^(sign|0x80000000u);
        words larger=(words)(ordered>maximum);
        maximum=(larger&ordered)|(~larger&maximum);
        invalid|=(words)((bits&0x7f800000u)==0x7f800000u);
    }
    for(int bytes=64;bytes>=4;bytes/=2) {
        words other=(words)Q6_V_vror_VR((HVX_Vector)maximum,bytes);
        words larger=(words)(other>maximum);
        maximum=(larger&other)|(~larger&maximum);
        invalid|=(words)Q6_V_vror_VR((HVX_Vector)invalid,bytes);
    }
    if(invalid[0]) return NAN;
    uint32_t ordered=maximum[0];
    for(;i<count;i++) {
        uint32_t bits;memcpy(&bits,array+i,4);
        if((bits&0x7f800000u)==0x7f800000u) return NAN;
        uint32_t item=bits^((0u-(bits>>31))|0x80000000u);
        if(item>ordered) ordered=item;
    }
    uint32_t bits=(ordered&0x80000000u)?ordered^0x80000000u:~ordered;
    float result;memcpy(&result,&bits,4);
    return result;
}
/* Convert row-major half rows into HMX's adjacent-row pairs. Integer-only copies. */
void kiyori_pack_rows(__fp16 *restrict dst,const __fp16 *restrict src,int rows,int columns,int column_tiles) {
    int tiles=(columns+31)/32;
    if (columns%64==0) {
        int row_tiles=(rows+31)/32;
        HVX_Vector zero=Q6_V_vzero();
        for(int rb=0;rb<row_tiles;rb++) for(int pair=0;pair<16;pair++) {
            int a=rb*32+pair*2,b=a+1;
            for(int cb=0;cb<columns/64;cb++) {
                HVX_Vector one=a<rows?*((const HVX_Vector *)(src+a*columns+cb*64)):zero;
                HVX_Vector two=b<rows?*((const HVX_Vector *)(src+b*columns+cb*64)):zero;
                HVX_VectorPair interleaved=Q6_W_vshuff_VVR(two,one,-2);
                int tile0=column_tiles?(cb*2)*row_tiles+rb:rb*tiles+cb*2;
                int tile1=column_tiles?(cb*2+1)*row_tiles+rb:tile0+1;
                *(HVX_Vector *)(dst+tile0*1024+pair*64)=Q6_V_lo_W(interleaved);
                *(HVX_Vector *)(dst+tile1*1024+pair*64)=Q6_V_hi_W(interleaved);
            }
        }
        return;
    }
    for (int rb=0;rb<(rows+31)/32;rb++) for(int cb=0;cb<tiles;cb++) {
        uint16_t *output=(uint16_t *)(dst+(column_tiles?cb*((rows+31)/32)+rb:rb*tiles+cb)*1024);
        for(int pair=0;pair<16;pair++) {
            int a=rb*32+pair*2,b=a+1;
            const uint16_t *one=(const uint16_t *)src+(a<rows?a:0)*columns+cb*32;
            const uint16_t *two=(const uint16_t *)src+(b<rows?b:0)*columns+cb*32;
            if (b<rows && cb*32+32<=columns) {
#pragma clang loop vectorize(enable)
                for(int j=0;j<32;j++) {output[pair*64+j*2]=one[j];output[pair*64+j*2+1]=two[j];}
            } else {
                for(int j=0;j<32;j++) {
                    output[pair*64+j*2]=(a<rows && cb*32+j<columns)?one[j]:0;
                    output[pair*64+j*2+1]=(b<rows && cb*32+j<columns)?two[j]:0;
                }
            }
        }
    }
}
void kiyori_pack_transpose(__fp16 *restrict dst,const __fp16 *restrict src,int rows,int columns) {
    int tiles=columns/32;
    const uint16_t *input=(const uint16_t *)src;
    for(int rb=0;rb<(rows+31)/32;rb++) for(int cb=0;cb<tiles;cb++) {
        uint16_t *output=(uint16_t *)dst+(rb*tiles+cb)*1024;
        int valid=rows-rb*32<32?rows-rb*32:32;
        for(int pair=0;pair<16;pair++) {
            for(int j=0;j<valid;j++) {
                const uint16_t *in=input+(rb*32+j)*columns+cb*32+pair*2;
                output[pair*64+j*2]=in[0];output[pair*64+j*2+1]=in[1];
            }
            for(int j=valid;j<32;j++) {output[pair*64+j*2]=0;output[pair*64+j*2+1]=0;}
        }
    }
}
/* All callers provide word-aligned buffers and byte counts divisible by four. */
void kiyori_copy_words(void *restrict dst,const void *restrict src,int bytes) {
    uint32_t *d=dst;const uint32_t *s=src;
    typedef uint32_t vector_words __attribute__((vector_size(128)));
    int i=0;
    for(;i+32<=bytes/4;i+=32) *(vector_words *)(d+i)=*(const vector_words *)(s+i);
    for(;i<bytes/4;i++) d[i]=s[i];
}
void kiyori_zero_words(void *dst,int bytes) {
    uint32_t *d=dst;
    typedef uint32_t vector_words __attribute__((vector_size(128)));
    int i=0;
    vector_words zero={0};
    for(;i+32<=bytes/4;i+=32) *(vector_words *)(d+i)=zero;
    for(;i<bytes/4;i++) d[i]=0;
}
void kiyori_unpack_scores(float *restrict dst,const float *restrict tile,int rows,int stride) {
    for(int row=0;row<rows;row+=2) {
        const HVX_Vector *s=(const HVX_Vector *)(tile+(row/2)*64);
        HVX_VectorPair separated=Q6_W_vdeal_VVR(s[1],s[0],-4);
        *(HVX_Vector *)(dst+row*stride)=Q6_V_lo_W(separated);
        if(row+1<rows) *(HVX_Vector *)(dst+(row+1)*stride)=Q6_V_hi_W(separated);
    }
}
void kiyori_merge_tile(float *restrict dst,const float *restrict tile,int rows,int stride,
                       const float *restrict keep,const float *restrict mix,int first) {
    typedef float floats __attribute__((vector_size(128)));
    for(int row=0;row<rows;row+=2) {
        const HVX_Vector *s=(const HVX_Vector *)(tile+(row/2)*64);
        HVX_VectorPair separated=Q6_W_vdeal_VVR(s[1],s[0],-4);
        floats one=(floats)Q6_V_lo_W(separated),two=(floats)Q6_V_hi_W(separated);
        floats *out=(floats *)(dst+row*stride);
        *out=first?one:*out*keep[row]+one*mix[row];
        if(row+1<rows) {
            out=(floats *)(dst+(row+1)*stride);
            *out=first?two:*out*keep[row+1]+two*mix[row+1];
        }
    }
}
void kiyori_merge_factors(float *restrict global_m,float *restrict global_l,
                         const float *restrict block_m,const float *restrict block_l,
                         float *restrict keep,float *restrict mix,int rows,int first) {
    if(first) {
        for(int row=0;row<rows;row++) {
            global_m[row]=block_m[row];global_l[row]=block_l[row];keep[row]=0.f;mix[row]=1.f;
        }
        return;
    }
#pragma clang loop vectorize(enable)
    for(int row=0;row<rows;row++) {
        float maximum=global_m[row]>block_m[row]?global_m[row]:block_m[row];
        keep[row]=global_m[row]-maximum;mix[row]=block_m[row]-maximum;global_m[row]=maximum;
    }
    kiyori_exp_inplace(keep,0.f,rows);kiyori_exp_inplace(mix,0.f,rows);
#pragma clang loop vectorize(enable)
    for(int row=0;row<rows;row++) {
        float a=global_l[row]*keep[row],b=block_l[row]*mix[row],sum=a+b;
        uint32_t bits;memcpy(&bits,&sum,4);
        bits=0x7ef311c3u-bits;
        float inverse;memcpy(&inverse,&bits,4);
        /* Positive normal sums in [1,65536]. Four FP32 Newton refinements. */
        inverse=inverse*(2.f-sum*inverse);
        inverse=inverse*(2.f-sum*inverse);
        inverse=inverse*(2.f-sum*inverse);
        inverse=inverse*(2.f-sum*inverse);
        global_l[row]=sum;keep[row]=a*inverse;mix[row]=b*inverse;
    }
}
int kiyori_copy_finite(float *restrict dst,const float *restrict src,int count) {
    typedef uint32_t words __attribute__((vector_size(128)));
    typedef uint32_t unaligned_words __attribute__((vector_size(128),aligned(4)));
    words invalid={0};
    int i=0;
    for(;i+32<=count;i+=32) {
        words bits=*(const words *)(src+i);
        invalid|=(words)((bits&0x7f800000u)==0x7f800000u);
        *(unaligned_words *)(dst+i)=bits;
    }
    for(int lane=0;lane<32;lane++) if(invalid[lane]) return 14;
    for(;i<count;i++) {
        if(!__builtin_isfinite(src[i])) return 14;
        dst[i]=src[i];
    }
    return 0;
}
