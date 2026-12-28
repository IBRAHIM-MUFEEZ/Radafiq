#include <jni.h>
#include <openssl/crypto.h>
#include <openssl/evp.h>

JNIEXPORT jbyteArray JNICALL
Java_com_radafiq_data_security_OfflinePinKdf_deriveNative(
        JNIEnv *env, jclass type, jbyteArray pin, jbyteArray salt, jint output_bytes) {
    (void)type;
    const jsize salt_length = (*env)->GetArrayLength(env, salt);
    if ((*env)->GetArrayLength(env, pin) != 6 || salt_length == 0 || salt_length > 64 ||
        (output_bytes != 20 && output_bytes != 32)) {
        return NULL;
    }
    jbyte password[6];
    jbyte salt_bytes[64];
    unsigned char derived[32];
    (*env)->GetByteArrayRegion(env, pin, 0, 6, password);
    (*env)->GetByteArrayRegion(env, salt, 0, salt_length, salt_bytes);
    jbyteArray result = NULL;
    if (!(*env)->ExceptionCheck(env) &&
        PKCS5_PBKDF2_HMAC_SHA1((const char *)password, sizeof(password),
                              (const unsigned char *)salt_bytes, (size_t)salt_length,
                              1300000, (size_t)output_bytes, derived)) {
        result = (*env)->NewByteArray(env, output_bytes);
        if (result != NULL) {
            (*env)->SetByteArrayRegion(env, result, 0, output_bytes, (const jbyte *)derived);
        }
    }
    OPENSSL_cleanse(password, sizeof(password));
    OPENSSL_cleanse(derived, sizeof(derived));
    return result;
}
