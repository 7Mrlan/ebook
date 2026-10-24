#include <jni.h>
#include <hb.h>
#include <hb-subset.h>
#include <climits>
#include <initializer_list>
#include <memory>

namespace {
template<class T, void (*Destroy)(T*)>
using HbOwner = std::unique_ptr<T, decltype(Destroy)>;

// Subsetting these tables can discard shaping or artwork. Keep that font's original path instead.
bool needs_original(hb_face_t* face) {
    constexpr hb_tag_t tables[] = {
        HB_TAG('S','V','G',' '), HB_TAG('E','B','D','T'), HB_TAG('E','B','L','C'),
        HB_TAG('S','i','l','f'), HB_TAG('G','l','a','t'), HB_TAG('G','l','o','c'),
        HB_TAG('F','e','a','t'), HB_TAG('S','i','l','l'), HB_TAG('m','o','r','x'),
        HB_TAG('m','o','r','t'), HB_TAG('k','e','r','x'), HB_TAG('k','e','r','n'),
        HB_TAG('p','r','o','p'), HB_TAG('a','n','k','r'), HB_TAG('t','r','a','k'),
        HB_TAG('J','S','T','F'), HB_TAG('E','B','S','C'), HB_TAG('L','T','S','H')
    };
    for (const hb_tag_t tag : tables) {
        HbOwner<hb_blob_t, hb_blob_destroy> table(hb_face_reference_table(face, tag), hb_blob_destroy);
        if (hb_blob_get_length(table.get()) != 0) return true;
    }
    HbOwner<hb_blob_t, hb_blob_destroy> os2(hb_face_reference_table(face, HB_TAG('O','S','/','2')), hb_blob_destroy);
    unsigned int length = 0;
    const auto* data = reinterpret_cast<const unsigned char*>(hb_blob_get_data(os2.get(), &length));
    if (length >= 10 && (((static_cast<unsigned int>(data[8]) << 8) | data[9]) & 0x0100u)) return true;
    return false;
}

// JNI reports a specific I/O failure; an unreadable font must never become a successful empty subset.
void font_error(JNIEnv* env, const char* message) {
    env->ThrowNew(env->FindClass("java/io/IOException"), message);
}
}

// Each call owns its mmap and HarfBuzz objects, so cancelled/parallel book sessions share no native state.
extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_eyue_reader_engine_FontSubsetNative_subset(JNIEnv* env, jobject, jstring path, jintArray characters) {
    const char* filename = env->GetStringUTFChars(path, nullptr);
    if (!filename) return nullptr;
    HbOwner<hb_blob_t, hb_blob_destroy> blob(hb_blob_create_from_file_or_fail(filename), hb_blob_destroy);
    env->ReleaseStringUTFChars(path, filename);
    if (!blob) { font_error(env, "Cannot map the selected reader font"); return nullptr; }
    HbOwner<hb_face_t, hb_face_destroy> face(hb_face_create(blob.get(), 0), hb_face_destroy);
    if (hb_face_get_glyph_count(face.get()) == 0) {
        font_error(env, "The selected reader font has no decodable face"); return nullptr;
    }
    // An empty result means the original font is required, not a font decoding failure.
    if (needs_original(face.get())) return env->NewByteArray(0);
    HbOwner<hb_subset_input_t, hb_subset_input_destroy> input(hb_subset_input_create_or_fail(), hb_subset_input_destroy);
    if (!input) { font_error(env, "Cannot allocate reader font subset input"); return nullptr; }
    const jsize count = env->GetArrayLength(characters);
    jint* codepoints = env->GetIntArrayElements(characters, nullptr);
    if (!codepoints) return nullptr;
    for (jsize index = 0; index < count; ++index)
        hb_set_add(hb_subset_input_unicode_set(input.get()), static_cast<hb_codepoint_t>(codepoints[index]));
    env->ReleaseIntArrayElements(characters, codepoints, JNI_ABORT);
    // The default feature whitelist drops optional OpenType features. Reader CSS may use any of them.
    hb_set_t* features = hb_subset_input_set(input.get(), HB_SUBSET_SETS_LAYOUT_FEATURE_TAG);
    hb_set_clear(features);
    hb_set_invert(features);
    for (const hb_subset_sets_t names : {HB_SUBSET_SETS_NAME_ID, HB_SUBSET_SETS_NAME_LANG_ID}) {
        hb_set_t* retained = hb_subset_input_set(input.get(), names);
        hb_set_clear(retained);
        hb_set_invert(retained);
    }
    if (!hb_set_allocation_successful(features) || !hb_set_allocation_successful(hb_subset_input_unicode_set(input.get()))) {
        font_error(env, "Cannot allocate reader font character coverage"); return nullptr;
    }
    hb_subset_input_set_flags(input.get(), static_cast<hb_subset_flags_t>(HB_SUBSET_FLAGS_NOTDEF_OUTLINE |
        HB_SUBSET_FLAGS_DESUBROUTINIZE | HB_SUBSET_FLAGS_NAME_LEGACY | HB_SUBSET_FLAGS_GLYPH_NAMES));
    HbOwner<hb_face_t, hb_face_destroy> subset(hb_subset_or_fail(face.get(), input.get()), hb_face_destroy);
    if (!subset) { font_error(env, "HarfBuzz could not subset the selected reader font"); return nullptr; }
    HbOwner<hb_blob_t, hb_blob_destroy> output(hb_face_reference_blob(subset.get()), hb_blob_destroy);
    unsigned int size = 0;
    const char* bytes = hb_blob_get_data(output.get(), &size);
    if (!bytes || size == 0 || size > INT_MAX) {
        font_error(env, "HarfBuzz returned an invalid reader font subset"); return nullptr;
    }
    jbyteArray result = env->NewByteArray(static_cast<jsize>(size));
    if (result) env->SetByteArrayRegion(result, 0, static_cast<jsize>(size), reinterpret_cast<const jbyte*>(bytes));
    return result;
}
