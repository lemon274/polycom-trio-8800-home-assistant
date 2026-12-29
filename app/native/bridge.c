#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <opus.h>
#include "tensorflow/lite/experimental/microfrontend/lib/frontend.h"
#include "tensorflow/lite/experimental/microfrontend/lib/frontend_util.h"

#define API(name) Java_local_trio_Native_##name
typedef struct {
    struct FrontendState front;
    OpusEncoder *encoder;
    OpusDecoder *decoder;
} Engine;
static void release(Engine *e){
    if (!e) return;
    FrontendFreeStateContents(&e->front);
    if(e->encoder) opus_encoder_destroy(e->encoder);
    if(e->decoder) opus_decoder_destroy(e->decoder);
    free(e);
}
JNIEXPORT jlong JNICALL API(create)(JNIEnv *env, jclass cls) {
    struct FrontendConfig c;
    FrontendFillConfigWithDefaults(&c);
    c.window.size_ms=30; c.window.step_size_ms=10;
    c.filterbank.num_channels=40;
    c.filterbank.lower_band_limit=125.0f; c.filterbank.upper_band_limit=7500.0f;
    c.noise_reduction.smoothing_bits=10;
    c.noise_reduction.even_smoothing=.025f; c.noise_reduction.odd_smoothing=.06f;
    c.noise_reduction.min_signal_remaining=.05f;
    c.pcan_gain_control.enable_pcan=1; c.pcan_gain_control.strength=.95f;
    c.pcan_gain_control.offset=80.0f; c.pcan_gain_control.gain_bits=21;
    c.log_scale.enable_log=1; c.log_scale.scale_shift=6;
    Engine *e=calloc(1,sizeof(Engine));
    if (!e) return 0;
    if (!FrontendPopulateState(&c,&e->front,16000)) { release(e); return 0; }
    int err=0;
    e->encoder=opus_encoder_create(16000,1,OPUS_APPLICATION_VOIP,&err);
    e->decoder=opus_decoder_create(16000,1,&err);
    if (!e->encoder || !e->decoder) { release(e); return 0; }
    opus_encoder_ctl(e->encoder,OPUS_SET_BITRATE(24000));
    opus_encoder_ctl(e->encoder,OPUS_SET_COMPLEXITY(4));
    return (jlong)(intptr_t)e;
}
JNIEXPORT void JNICALL API(free)(JNIEnv *env, jclass cls, jlong ptr) {
    release((Engine *)(intptr_t)ptr);
}
JNIEXPORT jint JNICALL API(features)(JNIEnv *env,jclass cls,jlong ptr,jshortArray src,jint pos,jbyteArray dst) {
    Engine *e=(Engine *)(intptr_t)ptr;
    if (!e || pos<0 || pos>(*env)->GetArrayLength(env,src)-160 || (*env)->GetArrayLength(env,dst)<40) return -1;
    int16_t pcm[160]; jbyte features[40]; size_t used=0;
    (*env)->GetShortArrayRegion(env,src,pos,160,pcm);
    struct FrontendOutput out=FrontendProcessSamples(&e->front,pcm,160,&used);
    if(used!=160) return -1;
    if(out.size==0) return 0;
    if(out.size!=40) return -1;
    for(int i=0;i<40;i++){
        int v=((int)out.values[i]*256+333)/666-128;
        features[i]=(jbyte)(v>127?127:v);
    }
    (*env)->SetByteArrayRegion(env,dst,0,40,features);
    return 1;
}
JNIEXPORT jint JNICALL API(encode)(JNIEnv *env,jclass cls,jlong ptr,jshortArray src,jbyteArray dst) {
    Engine *e=(Engine *)(intptr_t)ptr;
    if(!e || (*env)->GetArrayLength(env,src)<320 || (*env)->GetArrayLength(env,dst)<1287) return -1;
    int16_t pcm[320]; unsigned char buf[1275];
    (*env)->GetShortArrayRegion(env,src,0,320,pcm);
    int n=opus_encode(e->encoder,pcm,320,buf,sizeof(buf));
    if(n>0) (*env)->SetByteArrayRegion(env,dst,12,n,(jbyte*)buf);
    return n;
}
JNIEXPORT jint JNICALL API(decode)(JNIEnv *env,jclass cls,jlong ptr,jbyteArray packet,jint offset,jint size,jshortArray dst){
    Engine *e=(Engine *)(intptr_t)ptr;
    if(!e ||size<=0||size>1275||offset<0||offset>(*env)->GetArrayLength(env,packet)-size||(*env)->GetArrayLength(env,dst)<1920) return -1;
    unsigned char buf[1275]; int16_t pcm[1920];
    (*env)->GetByteArrayRegion(env,packet,offset,size,(jbyte*)buf);
    int n=opus_decode(e->decoder,buf,size,pcm,1920,0);
    if(n>0) (*env)->SetShortArrayRegion(env,dst,0,n,pcm);
    return n;
}
