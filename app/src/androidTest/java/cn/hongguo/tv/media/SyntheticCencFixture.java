package cn.hongguo.tv.media;

import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Builds encrypted test media from the generated, account-free prefetch video asset. */
final class SyntheticCencFixture {
    final byte[] encrypted;
    final String spade;

    SyntheticCencFixture(byte[] clear) throws Exception {
        byte[] key = Arrays.copyOf(MessageDigest.getInstance("SHA-256")
                .digest("local-cenc-backup-fixture".getBytes(StandardCharsets.US_ASCII)), 16);
        spade = wrap(key);
        int[] sizes = Decryptor.videoSampleSizes(clear), offsets = Decryptor.videoSampleOffsets(clear);
        if (sizes == null || offsets == null || sizes.length == 0 || sizes.length != offsets.length)
            throw new IllegalArgumentException("Fixture has no video sample table");
        byte[] content = clear.clone();
        ByteArrayOutputStream ivs = new ByteArrayOutputStream();
        for (int sample = 0; sample < sizes.length; sample++) {
            byte[] iv = new byte[16];
            for (int part = 0; part < 8; part++) iv[part] = (byte) ((long) sample >>> (56 - part * 8));
            ivs.write(iv, 0, 8);
            Cipher cipher = Cipher.getInstance("AES/CTR/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
            byte[] bytes = cipher.doFinal(content, offsets[sample], sizes[sample]);
            System.arraycopy(bytes, 0, content, offsets[sample], bytes.length);
        }
        byte[] senc = box("senc", concat(new byte[4], integer(sizes.length), ivs.toByteArray()));
        Decryptor.Box moov = Decryptor.findFirst(clear, 0, clear.length, "moov");
        if (moov == null) throw new IllegalArgumentException("Fixture has no movie box");
        byte[] wrappedMoov = rewrite(clear, moov.start, moov.end, senc);
        // Keep original sample offsets intact by replacing the old movie with a
        // same-size free box and appending the enlarged encrypted movie metadata.
        System.arraycopy("free".getBytes(StandardCharsets.US_ASCII), 0, content, moov.start + 4, 4);
        encrypted = concat(content, wrappedMoov);
    }

    private static byte[] rewrite(byte[] source, int from, int to, byte[] senc) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        for (int offset = from; offset < to; ) {
            int size = number(source, offset);
            if (size < 8 || offset + size > to) throw new IllegalArgumentException("Malformed fixture box");
            String type = new String(source, offset + 4, 4, StandardCharsets.US_ASCII);
            byte[] result;
            if ("moov".equals(type) || "trak".equals(type) || "mdia".equals(type)
                    || "minf".equals(type) || "stbl".equals(type)) {
                byte[] children = rewrite(source, offset + 8, offset + size, senc);
                if ("stbl".equals(type)) children = concat(children, senc);
                result = box(type, children);
            } else if ("stsd".equals(type)) {
                int entry = offset + 16, entryBytes = number(source, entry);
                String codec = new String(source, entry + 4, 4, StandardCharsets.US_ASCII);
                if (!"avc1".equals(codec)) throw new IllegalArgumentException("Unexpected fixture codec");
                byte[] encryptedEntry = box("encv", concat(Arrays.copyOfRange(source, entry + 8, entry + entryBytes),
                        box("sinf", box("frma", codec.getBytes(StandardCharsets.US_ASCII)))));
                result = box("stsd", concat(Arrays.copyOfRange(source, offset + 8, offset + 16), encryptedEntry));
            } else result = Arrays.copyOfRange(source, offset, offset + size);
            output.write(result, 0, result.length);
            offset += size;
        }
        return output.toByteArray();
    }

    /** Inverse v1 wrapper for generated test bytes; no captured device or content key is used. */
    private static String wrap(byte[] key) {
        StringBuilder hex = new StringBuilder();
        for (byte value : key) hex.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
        byte[] wanted = ("1" + hex + "0").getBytes(StandardCharsets.US_ASCII);
        byte[] raw = new byte[wanted.length + 2];
        int previous14 = 0x55, previous16 = 0xfa;
        for (int index = 0; index < wanted.length; index++) {
            int transformed = ((wanted[index] & 255) + 0x15 + Integer.bitCount(index)) & 255;
            int source = transformed ^ ((index & 1) == 0 ? previous16 : previous14);
            raw[index + 1] = (byte) source;
            if ((index & 1) == 0) previous16 = source;
            else previous14 = source;
        }
        raw[0] = (byte) (raw[1] ^ raw[2] ^ 0x31);
        raw[raw.length - 1] = (byte) ('x' ^ raw[raw.length - 3] ^ raw[raw.length - 2]);
        return Base64.encodeToString(raw, Base64.NO_WRAP);
    }

    private static int number(byte[] bytes, int offset) {
        return ((bytes[offset] & 255) << 24) | ((bytes[offset + 1] & 255) << 16)
                | ((bytes[offset + 2] & 255) << 8) | (bytes[offset + 3] & 255);
    }
    private static byte[] integer(int value) {
        return new byte[]{(byte) (value >>> 24), (byte) (value >>> 16), (byte) (value >>> 8), (byte) value};
    }
    private static byte[] box(String type, byte[] payload) {
        return concat(integer(payload.length + 8), type.getBytes(StandardCharsets.US_ASCII), payload);
    }
    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        for (byte[] part : parts) output.write(part, 0, part.length);
        return output.toByteArray();
    }
}
