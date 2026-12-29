// Accelerate the same folded convolutions used by the JVM replay. No model or user state is retained.
#include <jni.h>
#include <math.h>
#include <stdlib.h>
#include <string.h>

static void run(const float *restrict input, const float *restrict weights, float *restrict work,
                float *restrict out, int h, int depth) {
    const int dilation[] = {1,1,2,4,1,2,4,1,2,4,1,1};
    const float *x = input;
    for (int layer=0;layer<=depth;layer++) {
        int end = layer == depth;
        int d = end ? 0 : dilation[layer];
        int in = layer ? h : 32;
        int width = end ? 27 : h;
        float *y = end ? out : work + (layer%2)*48*h;
        const float *bias = weights + (end ? 1 : 3)*in*width;
        for (int t=0;t<48;t++) {
            float *dst = y+t*width;
            memcpy(dst,bias,width*sizeof(float));
            for (int k=0;k<(end ? 1 : 3);k++) {
                int u=t+(k-1)*d;
                if (u<0 || u>=48) continue;
                const float *w = weights + k*in*width;
                for (int i=0;i<in;i++,w+=width) {
                    float a=x[u*in+i];
                    for (int j=0;j<width;j++) dst[j]+=a*w[j];
                }
            }
            if (!end) for (int j=0;j<width;j++) {
                float a=dst[j];
                dst[j]=a/(1.f+expf(-a))+(layer ? x[t*width+j] : 0.f);
            }
        }
        x=y;
        weights=bias+width;
    }
}

JNIEXPORT jfloatArray JNICALL Java_com_asis_reev_glide_SwipeNative_forward(
    JNIEnv *env, jobject self, jfloatArray input, jfloatArray weights, jboolean temporal) {
    (void)self;
    int h=temporal ? 128 : 96, depth=temporal ? 12 : 8;
    int n=3*h*(32+(depth-1)*h)+depth*h+(h+1)*27;
    if (!input || !weights || (*env)->GetArrayLength(env,input)!=48*32 || (*env)->GetArrayLength(env,weights)!=n) return NULL;
    float *work=malloc(2*48*h*sizeof(float));
    if (!work) return NULL;
    float x[48*32],out[48*27];
    (*env)->GetFloatArrayRegion(env,input,0,48*32,x);
    jfloat *w=(*env)->GetFloatArrayElements(env,weights,NULL);
    if (!w) { free(work); return NULL; }
    run(x,w,work,out,h,depth);
    (*env)->ReleaseFloatArrayElements(env,weights,w,JNI_ABORT);
    free(work);
    jfloatArray result=(*env)->NewFloatArray(env,48*27);
    if (result) (*env)->SetFloatArrayRegion(env,result,0,48*27,out);
    return result;
}
