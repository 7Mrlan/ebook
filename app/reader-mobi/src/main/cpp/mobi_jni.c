#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <fcntl.h>
#include <unistd.h>
#include <errno.h>
#include <limits.h>
#include "mobi.h"

/* The native parser owns its complete model until extraction finishes. Java receives only files,
 * never native pointers. Callbacks preserve the caller's CancellationException across cleanup. */
static void fail(JNIEnv *env, const char *reason, const char *message) {
    if ((*env)->ExceptionCheck(env)) return;
    jclass type = (*env)->FindClass(env, "com/eyue/reader/mobi/MobiConversionException");
    if (type) {
        char description[512];
        snprintf(description, sizeof(description), "%s: %s", reason, message);
        (*env)->ThrowNew(env, type, description);
        (*env)->DeleteLocalRef(env, type);
    }
}

/* JNI modified UTF-8 cannot represent supplementary filename characters as filesystem UTF-8.
 * Decode Java UTF-16 explicitly and reject embedded NUL/unpaired surrogate paths. */
static char *path_utf8(JNIEnv *env, jstring value) {
    jsize length = (*env)->GetStringLength(env, value);
    if (length <= 0 || length >= PATH_MAX) { fail(env, "IO", "Invalid path length"); return NULL; }
    const jchar *units = (*env)->GetStringChars(env, value, NULL);
    if (!units) return NULL;
    char *bytes = malloc((size_t)length * 4 + 1);
    if (!bytes) { (*env)->ReleaseStringChars(env, value, units); fail(env, "IO", "Cannot allocate path"); return NULL; }
    size_t offset = 0;
    for (jsize i = 0; i < length; i++) {
        unsigned int c = units[i];
        if (c >= 0xd800 && c <= 0xdbff && i + 1 < length && units[i + 1] >= 0xdc00 && units[i + 1] <= 0xdfff) {
            c = 0x10000 + ((c - 0xd800) << 10) + units[++i] - 0xdc00;
        } else if (!c || (c >= 0xd800 && c <= 0xdfff)) { free(bytes); bytes = NULL; break; }
        if (c < 0x80) bytes[offset++] = (char)c;
        else if (c < 0x800) { bytes[offset++] = (char)(0xc0 | (c >> 6)); bytes[offset++] = (char)(0x80 | (c & 0x3f)); }
        else if (c < 0x10000) { bytes[offset++] = (char)(0xe0 | (c >> 12)); bytes[offset++] = (char)(0x80 | ((c >> 6) & 0x3f)); bytes[offset++] = (char)(0x80 | (c & 0x3f)); }
        else { bytes[offset++] = (char)(0xf0 | (c >> 18)); bytes[offset++] = (char)(0x80 | ((c >> 12) & 0x3f)); bytes[offset++] = (char)(0x80 | ((c >> 6) & 0x3f)); bytes[offset++] = (char)(0x80 | (c & 0x3f)); }
    }
    (*env)->ReleaseStringChars(env, value, units);
    if (bytes && offset < PATH_MAX) bytes[offset] = 0;
    else { free(bytes); bytes = NULL; fail(env, "IO", "Invalid UTF-16 or oversized path"); }
    return bytes;
}

static int active(JNIEnv *env, jobject callback, jmethodID method) {
    (*env)->CallVoidMethod(env, callback, method);
    return !(*env)->ExceptionCheck(env);
}

static int write_part(JNIEnv *env, const char *directory, const char *prefix, const MOBIPart *part) {
    MOBIFileMeta meta = mobi_get_filemeta_by_type(part->type);
    char path[PATH_MAX];
    if (part->size == 0 || part->data == NULL) {
        fail(env, "CORRUPT", "Empty reconstructed part");
        return 0;
    }
    if (part->size > (size_t) 512 * 1024 * 1024) {
        fail(env, "LIMIT_EXCEEDED", "Reconstructed resource exceeds 512 MiB");
        return 0;
    }
    if (part->type == T_UNKNOWN || part->type == T_BREAK || part->type == T_FONT || part->type == T_AUDIO || part->type == T_VIDEO) {
        fail(env, "UNSUPPORTED", "Unknown or still-encoded resource; refusing a lossy EPUB");
        return 0;
    }
    int length;
    if (part->type == T_OPF) length = snprintf(path, sizeof(path), "%s/content.opf", directory);
    else length = snprintf(path, sizeof(path), "%s/%s%05zu.%s", directory, prefix, part->uid, meta.extension);
    if (length < 0 || (size_t) length >= sizeof(path)) {
        fail(env, "IO", "Resource path too long");
        return 0;
    }
    /* O_EXCL and O_NOFOLLOW prevent overwrites and symlink traversal even on malformed input. */
    int fd = open(path, O_CREAT | O_EXCL | O_WRONLY | O_NOFOLLOW, 0600);
    if (fd < 0) { fail(env, "IO", "Cannot create extracted resource"); return 0; }
    FILE *file = fdopen(fd, "wb");
    if (!file) { close(fd); fail(env, "IO", "Cannot open extracted resource"); return 0; }
    int ok = fwrite(part->data, 1, part->size, file) == part->size;
    if (fclose(file) != 0) ok = 0;
    if (!ok) fail(env, "IO", "Cannot write extracted resource");
    return ok;
}

JNIEXPORT void JNICALL Java_com_eyue_reader_mobi_NativeMobi_extract(
    JNIEnv *env, jclass ignored, jstring source, jstring destination, jobject callback) {
    (void) ignored;
    MOBIData *document = NULL;
    MOBIRawml *raw = NULL;
    char *source_path = NULL, *destination_path = NULL;
    jclass runnable = NULL;
    FILE *input = NULL;
    if (!source || !destination || !callback) { fail(env, "IO", "Null conversion argument"); return; }
    runnable = (*env)->GetObjectClass(env, callback);
    jmethodID method = (*env)->GetMethodID(env, runnable, "run", "()V");
    if (!method || !active(env, callback, method)) goto cleanup;
    source_path = path_utf8(env, source);
    if (!source_path) goto cleanup;
    destination_path = path_utf8(env, destination);
    if (!destination_path) goto cleanup;
    struct stat status;
    if (stat(source_path, &status) != 0 || !S_ISREG(status.st_mode)) { fail(env, "IO", "Source is not a regular file"); goto cleanup; }
    if (status.st_size < 78) { fail(env, "CORRUPT", "Truncated Palm database header"); goto cleanup; }
    if ((unsigned long long) status.st_size > 512ULL * 1024 * 1024) { fail(env, "LIMIT_EXCEEDED", "MOBI input exceeds 512 MiB"); goto cleanup; }
    if (lstat(destination_path, &status) != 0 || !S_ISDIR(status.st_mode)) { fail(env, "IO", "Destination must be an existing directory"); goto cleanup; }
    int fd = open(source_path, O_RDONLY | O_NOFOLLOW);
    if (fd < 0) { fail(env, "IO", "Cannot open source"); goto cleanup; }
    if (fstat(fd, &status) != 0 || !S_ISREG(status.st_mode) || status.st_size < 78 || (unsigned long long) status.st_size > 512ULL * 1024 * 1024) {
        close(fd); fail(env, "LIMIT_EXCEEDED", "Opened source violates input bounds"); goto cleanup;
    }
    input = fdopen(fd, "rb");
    if (!input) { close(fd); fail(env, "IO", "Cannot read source"); goto cleanup; }
    document = mobi_init();
    if (!document) { fail(env, "IO", "Cannot allocate libmobi document"); goto cleanup; }
    MOBI_RET result = mobi_load_file(document, input);
    if (result != MOBI_SUCCESS) { fail(env, result == MOBI_FILE_UNSUPPORTED ? "UNSUPPORTED" : "CORRUPT", "libmobi failed to read Palm/MOBI records"); goto cleanup; }
    if (!active(env, callback, method)) goto cleanup;
    if ((document->rh && document->rh->encryption_type != 0) || (document->next && document->next->rh && document->next->rh->encryption_type != 0)) { fail(env, "ENCRYPTED", "Encrypted MOBI is not supported"); goto cleanup; }
    if (mobi_get_text_maxsize(document) > (size_t) 256 * 1024 * 1024) { fail(env, "LIMIT_EXCEEDED", "Uncompressed text exceeds 256 MiB"); goto cleanup; }
    if (mobi_is_replica(document)) { fail(env, "UNSUPPORTED", "Print Replica MOBI must be imported as PDF"); goto cleanup; }
    raw = mobi_init_rawml(document);
    if (!raw) { fail(env, "IO", "Cannot allocate reconstruction state"); goto cleanup; }
    result = mobi_parse_rawml(raw, document);
    if (result != MOBI_SUCCESS) {
        char description[96];
        snprintf(description, sizeof(description), "libmobi reconstruction failed (code %d)", result);
        fail(env, "CORRUPT", description);
        goto cleanup;
    }
    if (!active(env, callback, method)) goto cleanup;
    if (!raw->markup) { fail(env, "CORRUPT", "MOBI contains no reconstructed body"); goto cleanup; }
    size_t count = 0, total = 0;
    for (int group = 0; group < 3; ++group) {
        MOBIPart *part = group == 0 ? raw->markup : group == 1 ? (raw->flow ? raw->flow->next : NULL) : raw->resources;
        const char *prefix = group == 0 ? "part" : group == 1 ? "flow" : "resource";
        while (part) {
            if (!active(env, callback, method)) goto cleanup;
            if (++count > 100000 || part->size > (size_t) 1024 * 1024 * 1024 - total) {
                fail(env, "LIMIT_EXCEEDED", "Reconstruction exceeds resource/size budget"); goto cleanup;
            }
            total += part->size;
            if (!write_part(env, destination_path, prefix, part)) goto cleanup;
            part = part->next;
        }
    }
cleanup:
    if (raw) mobi_free_rawml(raw);
    if (document) mobi_free(document);
    if (input) fclose(input);
    free(source_path);
    free(destination_path);
    if (runnable) (*env)->DeleteLocalRef(env, runnable);
}
