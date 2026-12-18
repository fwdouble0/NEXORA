#include <jni.h>

extern "C"
JNIEXPORT jstring JNICALL
Java_dev_nexora_host_MainActivity_nativeCoreStatus(JNIEnv* env, jobject) {
    return env->NewStringUTF("loaded (bootstrap)");
}
