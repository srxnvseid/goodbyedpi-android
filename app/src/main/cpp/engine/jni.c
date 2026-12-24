#include <jni.h>
#include <stdbool.h>
#include <string.h>

#include "config.h"
#include "dnsfb.h"
#include "guard.h"
#include "hev-main.h"
#include "loop.h"

JNIEXPORT jint JNICALL
Java_io_github_srxnvseid_goodbyedpi_Native_engineRun(JNIEnv *env, jobject thiz,
                                                     jint port, jint splitPos,
                                                     jboolean fakeOn, jint fakeTtl,
                                                     jboolean ipv6, jboolean disorder,
                                                     jboolean tlsrec, jboolean hostSplit,
                                                     jstring dns4, jint dns4Port,
                                                     jstring dns6, jint dns6Port) {
    (void)thiz;
    struct engine_cfg cfg;
    memset(&cfg, 0, sizeof(cfg));
    cfg.split_pos = (int)splitPos;
    cfg.fake_on = (fakeOn == JNI_TRUE);
    cfg.fake_ttl = (int)fakeTtl;
    cfg.ipv6 = (ipv6 == JNI_TRUE);
    cfg.disorder = (disorder == JNI_TRUE);
    cfg.tlsrec = (tlsrec == JNI_TRUE);
    cfg.host_split = (hostSplit == JNI_TRUE);
    cfg.dns4_port = (int)dns4Port;
    cfg.dns6_port = (int)dns6Port;
    if (dns4) {
        const char *s = (*env)->GetStringUTFChars(env, dns4, NULL);
        if (s) {
            strncpy(cfg.dns4, s, sizeof(cfg.dns4) - 1);
            (*env)->ReleaseStringUTFChars(env, dns4, s);
        }
    }
    if (dns6) {
        const char *s = (*env)->GetStringUTFChars(env, dns6, NULL);
        if (s) {
            strncpy(cfg.dns6, s, sizeof(cfg.dns6) - 1);
            (*env)->ReleaseStringUTFChars(env, dns6, s);
        }
    }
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

JNIEXPORT void JNICALL
Java_io_github_srxnvseid_goodbyedpi_Native_setSystemDns(JNIEnv *env, jobject thiz,
                                                        jstring list) {
    (void)thiz;
    if (!list) {
        dnsfb_set_system(NULL);
        return;
    }
    const char *s = (*env)->GetStringUTFChars(env, list, NULL);
    if (s) {
        dnsfb_set_system(s);
        (*env)->ReleaseStringUTFChars(env, list, s);
    }
}

JNIEXPORT void JNICALL
Java_io_github_srxnvseid_goodbyedpi_Native_dnsPrimaryUnreachable(JNIEnv *env, jobject thiz) {
    (void)env;
    (void)thiz;
    dnsfb_hint_primary_dead();
}

JNIEXPORT jint JNICALL
Java_io_github_srxnvseid_goodbyedpi_Native_fakeState(JNIEnv *env, jobject thiz) {
    (void)env;
    (void)thiz;
    return (jint)guard_state();
}

JNIEXPORT jboolean JNICALL
Java_io_github_srxnvseid_goodbyedpi_Native_fakeOnTrial(JNIEnv *env, jobject thiz) {
    (void)env;
    (void)thiz;
    return guard_on_trial() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_io_github_srxnvseid_goodbyedpi_Native_dnsFallbackActive(JNIEnv *env, jobject thiz) {
    (void)env;
    (void)thiz;
    return dnsfb_primary_suspect() ? JNI_TRUE : JNI_FALSE;
}
