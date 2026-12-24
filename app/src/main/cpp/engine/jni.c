#include <jni.h>
#include <stdbool.h>
#include <string.h>

#include "config.h"
#include "dnsfb.h"
#include "guard.h"
#include "hev-main.h"
#include "loop.h"
#include "relay.h"

JNIEXPORT jint JNICALL
Java_io_github_srxnvseid_goodbyedpi_Native_engineRun(JNIEnv *env, jobject thiz,
                                                     jint port, jint splitPos,
                                                     jboolean fakeOn, jint fakeTtl,
                                                     jboolean ipv6, jboolean disorder,
                                                     jboolean tlsrec, jboolean hostSplit,
                                                     jstring dns4, jint dns4Port,
                                                     jstring dns6, jint dns6Port,
                                                     jboolean vary, jint encDnsPort) {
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
    cfg.vary = (vary == JNI_TRUE);
    cfg.enc_dns_port = (int)encDnsPort;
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

JNIEXPORT void JNICALL
Java_io_github_srxnvseid_goodbyedpi_Native_setProfile(JNIEnv *env, jobject thiz, jint splitPos,
                                                      jboolean fakeOn, jint fakeTtl,
                                                      jboolean disorder, jboolean tlsrec,
                                                      jboolean hostSplit, jboolean vary) {
    (void)env;
    (void)thiz;
    struct engine_cfg cfg;
    memset(&cfg, 0, sizeof(cfg));
    cfg.split_pos = (int)splitPos;
    cfg.fake_on = (fakeOn == JNI_TRUE);
    cfg.fake_ttl = (int)fakeTtl;
    cfg.disorder = (disorder == JNI_TRUE);
    cfg.tlsrec = (tlsrec == JNI_TRUE);
    cfg.host_split = (hostSplit == JNI_TRUE);
    cfg.vary = (vary == JNI_TRUE);
    relay_update_profile(&cfg);
}

JNIEXPORT void JNICALL
Java_io_github_srxnvseid_goodbyedpi_Native_dnsForgetHealth(JNIEnv *env, jobject thiz) {
    (void)env;
    (void)thiz;
    dnsfb_reset();
}

JNIEXPORT jintArray JNICALL
Java_io_github_srxnvseid_goodbyedpi_Native_stats(JNIEnv *env, jobject thiz) {
    (void)thiz;
    int st[RS_COUNT];
    jint out[RS_COUNT + 2];
    relay_stats(st);
    for (int i = 0; i < RS_COUNT; i++) {
        out[i] = (jint)st[i];
    }
    out[RS_COUNT] = (jint)guard_successes();
    out[RS_COUNT + 1] = (jint)guard_failures();
    jintArray arr = (*env)->NewIntArray(env, RS_COUNT + 2);
    if (arr) {
        (*env)->SetIntArrayRegion(env, arr, 0, RS_COUNT + 2, out);
    }
    return arr;
}
