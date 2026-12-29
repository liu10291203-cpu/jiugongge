#include <jni.h>
#include <stdio.h>
#include <string.h>
#include "rime_api.h"

#define JNI(name) Java_app_jiugong_ime_Rime_##name
#define LIMIT 40

// Access is serialized by the Java class monitor. No key events or commits
// reach Rime's editor. Only a fresh composition is queried, then discarded.
static RimeApi *api;
static RimeSessionId sid;

JNIEXPORT void JNICALL JNI(closeSession)(JNIEnv *env, jclass cls) {
    if (sid) api->destroy_session(sid);
    sid = 0;
}

JNIEXPORT jboolean JNICALL JNI(open)(JNIEnv *env, jclass cls, jstring folder, jboolean deploy) {
    const char *root = (*env)->GetStringUTFChars(env, folder, NULL);
    if (!root) return JNI_FALSE;
    char user[4096], schema[4096];
    snprintf(user, sizeof user, "%s/state", root);
    snprintf(schema, sizeof schema, "%s/jiugong.schema.yaml", root);
    if (!api) {
        api = rime_get_api();
        RIME_STRUCT(RimeTraits, traits);
        traits.shared_data_dir = root;
        traits.user_data_dir = user;
        traits.app_name = "rime.jiugong";
        traits.min_log_level = 3;
        traits.log_dir = "";
        api->setup(&traits);
        api->initialize(&traits);
        api->deployer_initialize(&traits);
    }
    (*env)->ReleaseStringUTFChars(env, folder, root);
    if (!RIME_PROVIDED(api, set_input)) return JNI_FALSE;
    if (deploy && (!api->deploy_config_file("default.yaml", "config_version")
                   || !api->deploy_schema(schema))) return JNI_FALSE;
    if (!sid) sid = api->create_session();
    if (!sid || !api->select_schema(sid, "jiugong")) {
        JNI(closeSession)(env, cls);
        return JNI_FALSE;
    }
    api->set_option(sid, "_no_learning", True);
    return JNI_TRUE;
}

JNIEXPORT jobjectArray JNICALL JNI(lookup)(JNIEnv *env, jclass cls, jstring input) {
    jclass string = (*env)->FindClass(env, "java/lang/String");
    jstring words[LIMIT];
    int n = 0;
    if (sid && (*env)->GetStringLength(env, input)) {
        const char *raw = (*env)->GetStringUTFChars(env, input, NULL);
        if (!raw) return NULL;
        api->clear_composition(sid);
        Bool ok = api->set_input(sid, raw);
        (*env)->ReleaseStringUTFChars(env, input, raw);
        RimeCandidateListIterator iter = {0};
        if (ok && api->candidate_list_begin(sid, &iter)) {
            while (n < LIMIT && api->candidate_list_next(&iter)) {
                if (!iter.candidate.text || !*iter.candidate.text) continue;
                // This pinned simplified dictionary contains BMP characters only.
                words[n] = (*env)->NewStringUTF(env, iter.candidate.text);
                if (!words[n]) break;
                n++;
            }
            api->candidate_list_end(&iter);
        }
        api->clear_composition(sid);
    }
    if ((*env)->ExceptionCheck(env)) return NULL;
    jobjectArray result = (*env)->NewObjectArray(env, n, string, NULL);
    if (result) for (int i = 0; i < n; ++i)
        (*env)->SetObjectArrayElement(env, result, i, words[i]);
    return result;
}
