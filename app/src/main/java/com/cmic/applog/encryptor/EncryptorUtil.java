package com.cmic.applog.encryptor;

/** Exact JNI owner registered by the unmodified official ARM32 Encryptor library. */
public final class EncryptorUtil {
    private EncryptorUtil() { }
    public static native byte[] ttEncrypt(byte[] input, int length);
}
