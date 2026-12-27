#include <jni.h>
#include <rime_api.h>
#include <memory>
#include <algorithm>
#include <stdexcept>
#include <string>
#include <vector>
#include "pinyin_choices.h"
#include "user_dictionary.h"

namespace {
RimeApi* api() { return rime_get_api(); }
bool initialized = false;
std::string shared_path, user_path;

std::string path_string(JNIEnv* env, jstring value) {
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) throw std::runtime_error("Cannot read Rime data path");
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

// Rime returns standard UTF-8. JNI NewStringUTF expects modified UTF-8, so
// decode through String(byte[], charset) to preserve supplementary characters.
jstring java_string(JNIEnv* env, const std::string& value) {
    auto bytes = env->NewByteArray(static_cast<jsize>(value.size()));
    if (!bytes) return nullptr;
    env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(value.size()),
                           reinterpret_cast<const jbyte*>(value.data()));
    auto type = env->FindClass("java/lang/String");
    auto constructor = env->GetMethodID(type, "<init>", "([BLjava/lang/String;)V");
    auto charset = env->NewStringUTF("UTF-8");
    auto result = static_cast<jstring>(env->NewObject(type, constructor, bytes, charset));
    env->DeleteLocalRef(bytes);
    env->DeleteLocalRef(charset);
    env->DeleteLocalRef(type);
    return result;
}

jobjectArray snapshot(JNIEnv* env, RimeSessionId session, bool consumed, const std::string& prefix = "") {
    std::vector<std::string> values{consumed ? "1" : "0", "", "", "", "0", "1"};
    RIME_STRUCT(RimeCommit, commit);
    if (api()->get_commit(session, &commit)) {
        if (commit.text) values[1] = commit.text;
        api()->free_commit(&commit);
    }
    values[1] = prefix + values[1];
    if (const char* raw = api()->get_input(session)) values[2] = raw;
    RIME_STRUCT(RimeContext, context);
    if (api()->get_context(session, &context)) {
        if (context.composition.preedit) values[3] = context.composition.preedit;
        values[4] = std::to_string(context.menu.page_no);
        values[5] = context.menu.is_last_page ? "1" : "0";
        for (int i = 0; i < context.menu.num_candidates; ++i) {
            values.emplace_back(context.menu.candidates[i].text ? context.menu.candidates[i].text : "");
        }
        api()->free_context(&context);
    }
    auto string_type = env->FindClass("java/lang/String");
    auto result = env->NewObjectArray(static_cast<jsize>(values.size()), string_type, nullptr);
    env->DeleteLocalRef(string_type);
    if (!result) return nullptr;
    for (size_t i = 0; i < values.size(); ++i) {
        auto value = java_string(env, values[i]);
        if (env->ExceptionCheck()) return nullptr;
        env->SetObjectArrayElement(result, static_cast<jsize>(i), value);
        env->DeleteLocalRef(value);
    }
    return result;
}

void fail(JNIEnv* env, const std::exception& error) {
    if (!env->ExceptionCheck()) env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), error.what());
}
}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_org_aeix_ime_NativeRime_open(JNIEnv* env, jclass, jstring shared, jstring user, jstring schema) {
    try {
        if (!initialized) {
            shared_path = path_string(env, shared);
            user_path = path_string(env, user);
            RIME_STRUCT(RimeTraits, traits);
            traits.shared_data_dir = shared_path.c_str();
            traits.user_data_dir = user_path.c_str();
            traits.distribution_name = "Aeix IME";
            traits.distribution_code_name = "aeix";
            traits.distribution_version = "0.4.6";
            traits.app_name = "rime.aeix";
            traits.log_dir = "";
            traits.min_log_level = 2;
            api()->setup(&traits);
            api()->initialize(&traits);
            api()->start_maintenance(True);
            api()->join_maintenance_thread();
            initialized = true;
        }
        auto session = api()->create_session();
        if (!session) throw std::runtime_error("Cannot create Rime session");
        const auto schema_id = path_string(env, schema);
        if (!api()->select_schema(session, schema_id.c_str())) {
            api()->destroy_session(session);
            throw std::runtime_error("Cannot load selected pinyin schema: " + schema_id);
        }
        api()->set_option(session, "ascii_mode", False);
        return static_cast<jlong>(session);
    } catch (const std::exception& error) { fail(env, error); return 0; }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_org_aeix_ime_NativeRime_selectSchema(JNIEnv* env, jclass, jlong session, jstring schema) {
    try {
        const auto schema_id = path_string(env, schema);
        aeix::ClearPinyinChoices(static_cast<uintptr_t>(session));
        api()->clear_composition(session);
        if (!api()->select_schema(session, schema_id.c_str())) {
            throw std::runtime_error("Cannot load selected pinyin schema: " + schema_id);
        }
        api()->set_option(session, "ascii_mode", False);
        return snapshot(env, session, True);
    } catch (const std::exception& error) { fail(env, error); return nullptr; }
}

extern "C" JNIEXPORT void JNICALL
Java_org_aeix_ime_NativeRime_setUserDictionary(JNIEnv* env, jclass, jlong session, jboolean allowed) {
    try {
        constexpr auto option = "_aeix_user_dictionary";
        const bool enabled = allowed == JNI_TRUE;
        api()->clear_composition(session);
        api()->set_option(session, option, enabled ? True : False);
        if (static_cast<bool>(api()->get_option(session, option)) != enabled) {
            throw std::runtime_error("Cannot set Rime editor policy");
        }
    } catch (const std::exception& error) { fail(env, error); }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_org_aeix_ime_NativeRime_key(JNIEnv* env, jclass, jlong session, jint key) {
    try {
        if (key == 0xff08 && aeix::UndoLastPinyinChoice(static_cast<uintptr_t>(session))) {
            return snapshot(env, session, True);
        }
        const auto consumed = api()->process_key(session, key, 0);
        const auto input = api()->get_input(session);
        if (!input || !*input) aeix::ClearPinyinChoices(static_cast<uintptr_t>(session));
        return snapshot(env, session, consumed);
    }
    catch (const std::exception& error) { fail(env, error); return nullptr; }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_org_aeix_ime_NativeRime_select(JNIEnv* env, jclass, jlong session, jint index) {
    try {
        const auto selected = api()->select_candidate_on_current_page(session, index);
        const auto input = api()->get_input(session);
        if (!input || !*input) aeix::ClearPinyinChoices(static_cast<uintptr_t>(session));
        return snapshot(env, session, selected);
    } catch (const std::exception& error) { fail(env, error); return nullptr; }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_org_aeix_ime_NativeRime_selectCandidate(JNIEnv* env, jclass, jlong session, jint index) {
    try {
        const auto selected = api()->select_candidate(session, static_cast<size_t>(index));
        const auto input = api()->get_input(session);
        if (!input || !*input) aeix::ClearPinyinChoices(static_cast<uintptr_t>(session));
        return snapshot(env, session, selected);
    }
    catch (const std::exception& error) { fail(env, error); return nullptr; }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_org_aeix_ime_NativeRime_pinyinChoices(JNIEnv* env, jclass, jlong session) {
    try {
        std::vector<std::string> values;
        for (const auto& choice : aeix::ReadPinyinChoices(static_cast<uintptr_t>(session))) {
            values.push_back(std::to_string(choice.syllable) + "\t" + choice.label + "\t" +
                std::to_string(choice.start) + "\t" + std::to_string(choice.end) + "\t" +
                (choice.selected ? "1" : "0"));
        }
        auto string_type = env->FindClass("java/lang/String");
        auto result = env->NewObjectArray(static_cast<jsize>(values.size()), string_type, nullptr);
        env->DeleteLocalRef(string_type);
        if (!result) return nullptr;
        for (size_t i = 0; i < values.size(); ++i) {
            auto value = java_string(env, values[i]);
            if (env->ExceptionCheck()) return nullptr;
            env->SetObjectArrayElement(result, static_cast<jsize>(i), value);
            env->DeleteLocalRef(value);
        }
        return result;
    } catch (const std::exception& error) { fail(env, error); return nullptr; }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_org_aeix_ime_NativeRime_selectPinyinChoice(JNIEnv* env, jclass, jlong session,
                                                jstring expectedInput, jint syllable,
                                                jint start, jint end) {
    try {
        const auto input = path_string(env, expectedInput);
        const bool selected = aeix::SelectPinyinChoice(static_cast<uintptr_t>(session), input,
            syllable, static_cast<size_t>(start), static_cast<size_t>(end));
        return snapshot(env, session, selected ? True : False);
    } catch (const std::exception& error) { fail(env, error); return nullptr; }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_org_aeix_ime_NativeRime_candidateBatch(JNIEnv* env, jclass, jlong session, jint offset, jint limit) {
    try {
        if (offset < 0 || limit <= 0) throw std::runtime_error("Invalid candidate list range");
        RimeCandidateListIterator iterator{};
        Bool hasMore = False;
        std::vector<std::string> candidates;
        if (api()->candidate_list_from_index(session, &iterator, offset)) {
            for (int i = 0; i <= limit; ++i) {
                if (!api()->candidate_list_next(&iterator)) break;
                if (i == limit) {
                    hasMore = True;
                    break;
                }
                candidates.emplace_back(iterator.candidate.text ? iterator.candidate.text : "");
                candidates.emplace_back(iterator.candidate.comment ? iterator.candidate.comment : "");
            }
            api()->candidate_list_end(&iterator);
        }
        std::vector<std::string> values{hasMore ? "1" : "0"};
        values.insert(values.end(), candidates.begin(), candidates.end());
        auto string_type = env->FindClass("java/lang/String");
        auto result = env->NewObjectArray(static_cast<jsize>(values.size()), string_type, nullptr);
        env->DeleteLocalRef(string_type);
        if (!result) return nullptr;
        for (size_t i = 0; i < values.size(); ++i) {
            auto value = java_string(env, values[i]);
            if (env->ExceptionCheck()) return nullptr;
            env->SetObjectArrayElement(result, static_cast<jsize>(i), value);
            env->DeleteLocalRef(value);
        }
        return result;
    } catch (const std::exception& error) { fail(env, error); return nullptr; }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_org_aeix_ime_NativeRime_clear(JNIEnv* env, jclass, jlong session) {
    try {
        aeix::ClearPinyinChoices(static_cast<uintptr_t>(session));
        api()->clear_composition(session);
        return snapshot(env, session, true);
    }
    catch (const std::exception& error) { fail(env, error); return nullptr; }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_org_aeix_ime_NativeRime_finish(JNIEnv* env, jclass, jlong session, jboolean convert) {
    try {
        std::string raw;
        if (convert) {
            api()->commit_composition(session);
            aeix::ClearPinyinChoices(static_cast<uintptr_t>(session));
        } else {
            RIME_STRUCT(RimeStatus, status);
            const bool has_status = api()->get_status(session, &status);
            const bool double_pinyin = has_status && status.schema_id &&
                std::string(status.schema_id) == "aeix_flypy";
            if (double_pinyin) {
                RIME_STRUCT(RimeContext, context);
                if (api()->get_context(session, &context)) {
                    if (context.composition.preedit) raw = context.composition.preedit;
                    api()->free_context(&context);
                }
            } else if (const char* input = api()->get_input(session)) {
                raw = input;
            }
            if (has_status) api()->free_status(&status);
            raw.erase(std::remove(raw.begin(), raw.end(), '\''), raw.end());
            aeix::ClearPinyinChoices(static_cast<uintptr_t>(session));
            api()->clear_composition(session);
        }
        return snapshot(env, session, true, raw);
    } catch (const std::exception& error) { fail(env, error); return nullptr; }
}

extern "C" JNIEXPORT void JNICALL
Java_org_aeix_ime_NativeRime_close(JNIEnv* env, jclass, jlong session) {
    try {
        aeix::ClearPinyinChoices(static_cast<uintptr_t>(session));
        api()->destroy_session(session);
    }
    catch (const std::exception& error) { fail(env, error); }
}

extern "C" JNIEXPORT jstring JNICALL
Java_org_aeix_ime_NativeRime_version(JNIEnv* env, jclass) {
    return java_string(env, api()->get_version());
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_org_aeix_ime_NativeRime_readDictionary(JNIEnv* env, jclass, jlong session) {
    try {
        const auto bytes = aeix::ReadUserDictionary(static_cast<uintptr_t>(session));
        auto result = env->NewByteArray(static_cast<jsize>(bytes.size()));
        if (result) env->SetByteArrayRegion(result, 0, static_cast<jsize>(bytes.size()),
                                             reinterpret_cast<const jbyte*>(bytes.data()));
        return result;
    } catch (const std::exception& error) { fail(env, error); return nullptr; }
}

extern "C" JNIEXPORT void JNICALL
Java_org_aeix_ime_NativeRime_writeDictionary(JNIEnv* env, jclass, jlong session, jlong tick, jbyteArray changes) {
    try {
        std::string bytes(env->GetArrayLength(changes), '\0');
        if (!bytes.empty()) env->GetByteArrayRegion(changes, 0, static_cast<jsize>(bytes.size()),
                                                    reinterpret_cast<jbyte*>(bytes.data()));
        if (!env->ExceptionCheck()) aeix::WriteUserDictionary(static_cast<uintptr_t>(session), tick, bytes);
    } catch (const std::invalid_argument& error) {
        env->ThrowNew(env->FindClass("java/lang/IllegalArgumentException"), error.what());
    } catch (const std::exception& error) { fail(env, error); }
}
