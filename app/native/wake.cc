#include <jni.h>
#include <new>
#include <cstring>
#include "tensorflow/lite/micro/micro_interpreter.h"
#include "tensorflow/lite/micro/micro_mutable_op_resolver.h"
#include "tensorflow/lite/micro/micro_resource_variable.h"

namespace {
struct Wake {
    alignas(16) uint8_t arena[65536]{};
    alignas(16) uint8_t modelData[65536]{};
    tflite::MicroMutableOpResolver<13> ops;
    tflite::MicroInterpreter *interpreter=nullptr;
    ~Wake(){ delete interpreter; }
    bool prepare() {
        const tflite::Model *model=tflite::GetModel(modelData);
        if(model->version()!=TFLITE_SCHEMA_VERSION) return false;
        if (ops.AddAssignVariable()!=kTfLiteOk || ops.AddCallOnce()!=kTfLiteOk ||
            ops.AddConcatenation()!=kTfLiteOk || ops.AddConv2D()!=kTfLiteOk ||
            ops.AddDepthwiseConv2D()!=kTfLiteOk || ops.AddFullyConnected()!=kTfLiteOk ||
            ops.AddLogistic()!=kTfLiteOk || ops.AddQuantize()!=kTfLiteOk ||
            ops.AddReadVariable()!=kTfLiteOk || ops.AddReshape()!=kTfLiteOk ||
            ops.AddSplitV()!=kTfLiteOk || ops.AddStridedSlice()!=kTfLiteOk ||
            ops.AddVarHandle()!=kTfLiteOk) return false;
        auto *alloc=tflite::MicroAllocator::Create(arena,sizeof(arena));
        if(!alloc) return false;
        auto *vars=tflite::MicroResourceVariables::Create(alloc,32);
        if(!vars) return false;
        interpreter=new(std::nothrow) tflite::MicroInterpreter(model,ops,alloc,vars);
        if(!interpreter||interpreter->AllocateTensors()!=kTfLiteOk) return false;
        auto *in=interpreter->input(0);
        auto *out=interpreter->output(0);
        return in&&out&&(in->bytes==120||in->bytes==80)&&out->bytes==1&&in->type==kTfLiteInt8&&out->type==kTfLiteUInt8;
    }
};
}
extern "C" JNIEXPORT jlong JNICALL Java_local_trio_Native_wakeCreate(JNIEnv *env,jclass,jbyteArray asset) {
    int n=env->GetArrayLength(asset);
    if(n<8||n>65536) return 0;
    Wake *w=new(std::nothrow) Wake;
    if(!w) return 0;
    env->GetByteArrayRegion(asset,0,n,reinterpret_cast<jbyte*>(w->modelData));
    if(std::memcmp(w->modelData+4,"TFL3",4)||!w->prepare()){ delete w;return 0; }
    return reinterpret_cast<intptr_t>(w);
}
extern "C" JNIEXPORT jint JNICALL Java_local_trio_Native_infer(JNIEnv *env,jclass,jlong handle,jbyteArray input){
    Wake *w=reinterpret_cast<Wake*>(static_cast<intptr_t>(handle));
    if(!w) return -1;
    auto *i=w->interpreter;
    const int n=static_cast<int>(i->input(0)->bytes);
    if(env->GetArrayLength(input)!=n) return -1;
    env->GetByteArrayRegion(input,0,n,i->input(0)->data.int8);
    if(i->Invoke()!=kTfLiteOk) return -1;
    return i->output(0)->data.uint8[0];
}
extern "C" JNIEXPORT void JNICALL Java_local_trio_Native_wakeFree(JNIEnv*,jclass,jlong handle){
    delete reinterpret_cast<Wake*>(static_cast<intptr_t>(handle));
}
