#include <jni.h>
#include <stdbool.h>
#include <string.h>

#include "config.h"
#include "hev-main.h"
#include "loop.h"

JNIEXPORT jint JNICALL
Java_io_github_srxnvseid_goodbyedpi_Native_engineRun(JNIEnv *env, jobject thiz,
                                                     jint port, jint splitPos,
                                                     jboolean fakeOn, jint fakeTtl,
                                                     jboolean ipv6) {
    (void)env;
    (void)thiz;
    struct engine_cfg cfg = {
        .split_pos = (int)splitPos,
        .fake_on = (fakeOn == JNI_TRUE),
        .fake_ttl = (int)fakeTtl,
        .ipv6 = (ipv6 == JNI_TRUE)
    };
    return engine_run((int)port, &cfg);
}

JNIEXPORT void JNICALL
Java_io_github_srxnvseid_goodbyedpi_Native_engineStop(JNIEnv *env, jobject thiz) {
    (void)env;
    (void)thiz;
    engine_stop();
}

JNIEXPORT jint JNICALL
Java_io_github_srxnvseid_goodbyedpi_Native_tunnelRun(JNIEnv *env, jobject thiz,
                                                     jstring configYaml, jint tunFd) {
    (void)thiz;
    if (!configYaml) {
        return -1;
    }
    const char *utf = (*env)->GetStringUTFChars(env, configYaml, NULL);
    if (!utf) {
        return -1;
    }
    unsigned int len = (unsigned int)strlen(utf);
    int res = hev_socks5_tunnel_main_from_str((const unsigned char *)utf, len, (int)tunFd);
    (*env)->ReleaseStringUTFChars(env, configYaml, utf);
    return res;
}

JNIEXPORT void JNICALL
Java_io_github_srxnvseid_goodbyedpi_Native_tunnelStop(JNIEnv *env, jobject thiz) {
    (void)env;
    (void)thiz;
    hev_socks5_tunnel_quit();
}
