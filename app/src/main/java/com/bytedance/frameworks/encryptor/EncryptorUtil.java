package com.bytedance.frameworks.encryptor;

/** JNI name and descriptor supplied by the packaged official Encryptor library. */
public final class EncryptorUtil {
    private EncryptorUtil() { }
    public static native byte[] ttEncrypt(byte[] input, int length);
}
