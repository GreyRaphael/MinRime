#include <jni.h>
#include <rime_api.h>
#include <rime/lever/user_dict_manager.h>
#include <rime/service.h>

#include <android/log.h>
#include <cstdint>
#include <cstdio>
#include <string>
#include <vector>

namespace {

constexpr const char* kLogTag = "MinRimeJNI";

std::string g_shared_dir;
std::string g_user_dir;
std::string g_app_name = "rime.minrime";
bool g_setup_done = false;
bool g_initialized = false;

std::string jstringToUtf8(JNIEnv* env, jstring input) {
    if (!input) return {};
    const char* chars = env->GetStringUTFChars(input, nullptr);
    if (!chars) return {};
    std::string out(chars);
    env->ReleaseStringUTFChars(input, chars);
    return out;
}

jstring utf8ToJstring(JNIEnv* env, const std::string& input) {
    return env->NewStringUTF(input.c_str());
}

void appendJsonEscaped(std::string& out, const char* raw) {
    out.push_back('"');
    if (raw) {
        for (const unsigned char* p = reinterpret_cast<const unsigned char*>(raw); *p; ++p) {
            unsigned char c = *p;
            switch (c) {
                case '"':  out += "\\\""; break;
                case '\\': out += "\\\\"; break;
                case '\b': out += "\\b"; break;
                case '\f': out += "\\f"; break;
                case '\n': out += "\\n"; break;
                case '\r': out += "\\r"; break;
                case '\t': out += "\\t"; break;
                default:
                    if (c < 0x20) {
                        char buf[8];
                        std::snprintf(buf, sizeof(buf), "\\u%04x", c);
                        out += buf;
                    } else {
                        out.push_back(static_cast<char>(c));
                    }
                    break;
            }
        }
    }
    out.push_back('"');
}

RimeTraits buildTraits() {
    RIME_STRUCT(RimeTraits, traits);
    traits.shared_data_dir = g_shared_dir.c_str();
    traits.user_data_dir = g_user_dir.c_str();
    traits.distribution_name = "MinRime";
    traits.distribution_code_name = "MinRime";
    traits.distribution_version = "0.2.4";
    traits.app_name = g_app_name.c_str();
    traits.min_log_level = 2;  // WARNING and above
    return traits;
}

}  // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_minrime_ime_rime_RimeNative_nativeStartup(
    JNIEnv* env,
    jobject /* thiz */,
    jstring sharedDir,
    jstring userDir,
    jstring appName) {
    RimeApi* api = rime_get_api();
    if (!api) return JNI_FALSE;

    g_shared_dir = jstringToUtf8(env, sharedDir);
    g_user_dir = jstringToUtf8(env, userDir);
    std::string app = jstringToUtf8(env, appName);
    if (!app.empty()) g_app_name = app;

    RimeTraits traits = buildTraits();
    if (!g_setup_done) {
        api->setup(&traits);
        g_setup_done = true;
    }
    if (g_initialized) {
        api->finalize();
        g_initialized = false;
    }

    api->initialize(&traits);
    api->start_maintenance(False);
    api->join_maintenance_thread();
    g_initialized = true;

    __android_log_print(ANDROID_LOG_INFO, kLogTag, "Rime initialized (userDir=%s)", g_user_dir.c_str());
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_minrime_ime_rime_RimeNative_nativeFinalize(JNIEnv* /* env */, jobject /* thiz */) {
    RimeApi* api = rime_get_api();
    if (!api || !g_initialized) return;
    api->finalize();
    g_initialized = false;
}

JNIEXPORT jboolean JNICALL
Java_com_minrime_ime_rime_RimeNative_nativeDeploy(JNIEnv* /* env */, jobject /* thiz */) {
    RimeApi* api = rime_get_api();
    if (!api || g_user_dir.empty()) return JNI_FALSE;

    if (g_initialized) {
        api->finalize();
        g_initialized = false;
    }
    RimeTraits traits = buildTraits();
    api->initialize(&traits);
    Bool started = api->start_maintenance(True);
    if (started) {
        api->join_maintenance_thread();
    }
    g_initialized = true;
    __android_log_print(ANDROID_LOG_INFO, kLogTag, "Rime deploy finished (started=%d)", started);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_minrime_ime_rime_RimeNative_nativeSyncUserData(JNIEnv* /* env */, jobject /* thiz */) {
    RimeApi* api = rime_get_api();
    if (!api || !g_initialized) return JNI_FALSE;
    Bool started = api->sync_user_data();
    if (started) {
        api->join_maintenance_thread();
    }
    return started ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_minrime_ime_rime_RimeNative_nativeRestoreUserDict(
    JNIEnv* env,
    jobject /* thiz */,
    jstring snapshotPath) {
    RimeApi* api = rime_get_api();
    if (!api || !g_initialized || !snapshotPath) return JNI_FALSE;
    std::string pathStr = jstringToUtf8(env, snapshotPath);
    if (pathStr.empty()) return JNI_FALSE;
    api->cleanup_all_sessions();
    api->join_maintenance_thread();
    rime::UserDictManager mgr(&rime::Service::instance().deployer());
    return mgr.Restore(rime::path(pathStr)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_com_minrime_ime_rime_RimeNative_nativeCreateSession(JNIEnv* /* env */, jobject /* thiz */) {
    RimeApi* api = rime_get_api();
    if (!api || !g_initialized) return 0;
    return static_cast<jlong>(api->create_session());
}

JNIEXPORT void JNICALL
Java_com_minrime_ime_rime_RimeNative_nativeDestroySession(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jlong sessionId) {
    RimeApi* api = rime_get_api();
    if (!api || !g_initialized || sessionId == 0) return;
    api->destroy_session(static_cast<RimeSessionId>(sessionId));
}

JNIEXPORT jboolean JNICALL
Java_com_minrime_ime_rime_RimeNative_nativeProcessKey(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jlong sessionId,
    jint keycode,
    jint mask) {
    RimeApi* api = rime_get_api();
    if (!api || !g_initialized || sessionId == 0) return JNI_FALSE;
    return api->process_key(static_cast<RimeSessionId>(sessionId), keycode, mask)
               ? JNI_TRUE
               : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_minrime_ime_rime_RimeNative_nativeClearComposition(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jlong sessionId) {
    RimeApi* api = rime_get_api();
    if (!api || !g_initialized || sessionId == 0) return;
    api->clear_composition(static_cast<RimeSessionId>(sessionId));
}

JNIEXPORT jstring JNICALL
Java_com_minrime_ime_rime_RimeNative_nativeGetCommit(
    JNIEnv* env,
    jobject /* thiz */,
    jlong sessionId) {
    RimeApi* api = rime_get_api();
    if (!api || !g_initialized || sessionId == 0) return nullptr;

    RIME_STRUCT(RimeCommit, commit);
    if (!api->get_commit(static_cast<RimeSessionId>(sessionId), &commit)) {
        return nullptr;
    }
    jstring result = commit.text ? env->NewStringUTF(commit.text) : nullptr;
    api->free_commit(&commit);
    return result;
}

JNIEXPORT jstring JNICALL
Java_com_minrime_ime_rime_RimeNative_nativeGetContextJson(
    JNIEnv* env,
    jobject /* thiz */,
    jlong sessionId,
    jint maxCandidates) {
    RimeApi* api = rime_get_api();
    if (!api || !g_initialized || sessionId == 0) return nullptr;

    RimeSessionId sid = static_cast<RimeSessionId>(sessionId);
    RIME_STRUCT(RimeContext, ctx);
    if (!api->get_context(sid, &ctx)) {
        return nullptr;
    }

    const char* preedit = ctx.composition.preedit ? ctx.composition.preedit : "";
    int cursorPos = ctx.composition.cursor_pos;
    int highlighted = ctx.menu.highlighted_candidate_index;
    bool composing = ctx.composition.length > 0;

    std::string json;
    json.reserve(1024);
    json += "{\"composing\":";
    json += composing ? "true" : "false";
    json += ",\"preedit\":";
    appendJsonEscaped(json, preedit);
    json += ",\"cursorPos\":";
    json += std::to_string(cursorPos);
    json += ",\"highlighted\":";
    json += std::to_string(highlighted);
    json += ",\"candidates\":[";

    int limit = maxCandidates > 0 ? maxCandidates : 60;
    RimeCandidateListIterator iter{};
    if (api->candidate_list_begin(sid, &iter)) {
        int count = 0;
        while (count < limit && api->candidate_list_next(&iter)) {
            if (count > 0) json.push_back(',');
            json += "{\"text\":";
            appendJsonEscaped(json, iter.candidate.text);
            json += ",\"comment\":";
            appendJsonEscaped(json, iter.candidate.comment ? iter.candidate.comment : "");
            json.push_back('}');
            ++count;
        }
        api->candidate_list_end(&iter);
    }

    json += "]}";
    api->free_context(&ctx);
    return utf8ToJstring(env, json);
}

JNIEXPORT jboolean JNICALL
Java_com_minrime_ime_rime_RimeNative_nativeSelectCandidate(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jlong sessionId,
    jint index) {
    RimeApi* api = rime_get_api();
    if (!api || !g_initialized || sessionId == 0 || index < 0) return JNI_FALSE;
    return api->select_candidate(static_cast<RimeSessionId>(sessionId), static_cast<size_t>(index))
               ? JNI_TRUE
               : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_minrime_ime_rime_RimeNative_nativeDeleteCandidate(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jlong sessionId,
    jint index) {
    RimeApi* api = rime_get_api();
    if (!api || !g_initialized || sessionId == 0 || index < 0) return JNI_FALSE;
    if (!RIME_API_AVAILABLE(api, delete_candidate)) return JNI_FALSE;
    return api->delete_candidate(static_cast<RimeSessionId>(sessionId), static_cast<size_t>(index))
               ? JNI_TRUE
               : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_minrime_ime_rime_RimeNative_nativeSelectSchema(
    JNIEnv* env,
    jobject /* thiz */,
    jlong sessionId,
    jstring schemaId) {
    RimeApi* api = rime_get_api();
    if (!api || !g_initialized || sessionId == 0 || !schemaId) return JNI_FALSE;
    std::string id = jstringToUtf8(env, schemaId);
    return api->select_schema(static_cast<RimeSessionId>(sessionId), id.c_str())
               ? JNI_TRUE
               : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_minrime_ime_rime_RimeNative_nativeGetCurrentSchema(
    JNIEnv* env,
    jobject /* thiz */,
    jlong sessionId) {
    RimeApi* api = rime_get_api();
    if (!api || !g_initialized || sessionId == 0) return nullptr;
    char buf[256] = {0};
    if (!api->get_current_schema(static_cast<RimeSessionId>(sessionId), buf, sizeof(buf))) {
        return nullptr;
    }
    return env->NewStringUTF(buf);
}

JNIEXPORT jstring JNICALL
Java_com_minrime_ime_rime_RimeNative_nativeGetSchemaListJson(
    JNIEnv* env,
    jobject /* thiz */) {
    RimeApi* api = rime_get_api();
    if (!api || !g_initialized) return utf8ToJstring(env, "[]");

    RimeSchemaList list{};
    if (!api->get_schema_list(&list)) {
        return utf8ToJstring(env, "[]");
    }

    std::string json = "[";
    for (size_t i = 0; i < list.size; ++i) {
        if (i > 0) json.push_back(',');
        json += "{\"id\":";
        appendJsonEscaped(json, list.list[i].schema_id);
        json += ",\"name\":";
        appendJsonEscaped(json, list.list[i].name);
        json.push_back('}');
    }
    json.push_back(']');
    api->free_schema_list(&list);
    return utf8ToJstring(env, json);
}

JNIEXPORT void JNICALL
Java_com_minrime_ime_rime_RimeNative_nativeSetOption(
    JNIEnv* env,
    jobject /* thiz */,
    jlong sessionId,
    jstring option,
    jboolean value) {
    RimeApi* api = rime_get_api();
    if (!api || !g_initialized || sessionId == 0 || !option) return;
    std::string opt = jstringToUtf8(env, option);
    api->set_option(static_cast<RimeSessionId>(sessionId), opt.c_str(), value ? True : False);
}

JNIEXPORT jboolean JNICALL
Java_com_minrime_ime_rime_RimeNative_nativeGetOption(
    JNIEnv* env,
    jobject /* thiz */,
    jlong sessionId,
    jstring option) {
    RimeApi* api = rime_get_api();
    if (!api || !g_initialized || sessionId == 0 || !option) return JNI_FALSE;
    std::string opt = jstringToUtf8(env, option);
    return api->get_option(static_cast<RimeSessionId>(sessionId), opt.c_str())
               ? JNI_TRUE
               : JNI_FALSE;
}

}  // extern "C"
