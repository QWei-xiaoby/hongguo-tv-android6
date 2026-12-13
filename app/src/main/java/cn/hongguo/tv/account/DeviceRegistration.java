package cn.hongguo.tv.account;

import android.content.Context;
import android.os.Build;
import android.os.Process;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.GZIPOutputStream;
import org.json.JSONException;
import org.json.JSONObject;

/** Single anonymous installation registration, never an account or identity pool. */
public final class DeviceRegistration {
    private static final int MAX_BYTES = 65536;
    private static final String APP_PACKAGE = "com.phoenix.read";
    private static final String VERSION = "7.4.7.32";
    private static final String VERSION_CODE = "74732";
    private static final String LIBRARY_SHA256_ARM64 = "e8cdc23d52b38509342c8a84a16fe2b18e381064cd41435d166c6436cd9769ca";
    // Official Maven com.bytedance.frameworks:encryptor:1.0.2.noasan-alpha.3.
    // Its ARM32 JNI owner is com.cmic.applog.encryptor, not the AAR's Java owner.
    // The unmodified library matches the sample codec on 22 offline fixtures.
    private static final String LIBRARY_SHA256_ARM32 = "c1083dbde675d48fd84e9650a7d36b4c12b21b8ae534abfb745b8fc9621ee06e";
    private static boolean encryptorLoaded;

    private DeviceRegistration() { }

    static boolean runtimeAvailable(boolean processIs64Bit, String librarySha256) {
        return (processIs64Bit ? LIBRARY_SHA256_ARM64 : LIBRARY_SHA256_ARM32).equals(librarySha256);
    }

    /** Local capability check only; it does not load native code or use the network. */
    public static boolean isRuntimeAvailable(Context context) {
        if (context == null) return false;
        try {
            String directory = context.getApplicationInfo().nativeLibraryDir;
            if (directory == null || directory.isEmpty()) return false;
            File library = new File(directory, "libEncryptor.so");
            return libraryIntegrityVerified(library, Process.is64Bit());
        } catch (RuntimeException | LinkageError error) {
            return false;
        }
    }

    static boolean libraryIntegrityVerified(File library, boolean processIs64Bit) {
        try (FileInputStream stream = new FileInputStream(library)) {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            int count;
            while ((count = stream.read(buffer)) != -1) hash.update(buffer, 0, count);
            return runtimeAvailable(processIs64Bit, hex(hash.digest()));
        } catch (Exception error) {
            return false;
        }
    }

    public interface Encryptor { byte[] encrypt(byte[] input) throws Exception; }

    /** Fixed stage only. Server text, native exception details and IDs never escape. */
    public static final class RegistrationException extends IOException {
        private final String code;
        private RegistrationException(String code) {
            super("Installation registration " + code);
            this.code = code;
        }
        public String code() { return code; }
    }

    /** Public distribution profile matches the independently successful single-install probe. */
    public static Map<String, String> profile(Context context) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("aid", "8662");
        values.put("app_name", "novelread");
        values.put("version_name", VERSION);
        values.put("version_code", VERSION_CODE);
        values.put("manifest_version_code", VERSION_CODE);
        values.put("update_version_code", VERSION_CODE);
        values.put("channel", "vivo_8662_64");
        values.put("device_platform", "android");
        values.put("device_type", platformString(Build.MODEL));
        values.put("device_brand", platformString(Build.BRAND));
        values.put("device_manufacturer", platformString(Build.MANUFACTURER));
        values.put("os_version", platformString(Build.VERSION.RELEASE));
        values.put("os_api", Integer.toString(Build.VERSION.SDK_INT));
        String[] abis = Build.SUPPORTED_ABIS;
        values.put("cpu_abi", abis == null || abis.length == 0 ? "unknown" : platformString(abis[0]));
        return Collections.unmodifiableMap(values);
    }

    /** The anonymous player routes require the complete Android content UA. */
    public static String userAgent(Context context) {
        return APP_PACKAGE + "/" + VERSION_CODE + " (Linux; U; Android "
                + userAgentPart(Build.VERSION.RELEASE) + "; zh_CN; " + userAgentPart(Build.MODEL)
                + "; Build/" + userAgentPart(Build.ID) + ";tt-ok/3.12.13.20)";
    }

    private static String userAgentPart(String value) {
        // Build values are device-local, not request or account data. Still
        // keep their control characters out of the resulting HTTP header.
        return platformString(value).replaceAll("[\\x00-\\x1f\\x7f]", " ");
    }

    public static DeviceIdentityMigration.Registrar registrar(Context context) {
        final Context application = context.getApplicationContext();
        return seed -> register(application, seed);
    }

    /** GZIP is closed before the native encryptor sees its complete byte array. */
    public static byte[] encode(Map<String, String> profile, DeviceIdentityMigration.Seed seed,
                                long now, Encryptor encryptor) throws RegistrationException {
        if (profile == null || seed == null || now <= 0 || encryptor == null) throw failure("ENCODE");
        byte[] compressed = null;
        try {
            JSONObject header = new JSONObject();
            for (String key : new String[]{"aid", "version_code", "manifest_version_code", "update_version_code", "os_api"}) {
                String value = required(profile, key);
                if (!value.matches("[1-9][0-9]{0,9}")) throw failure("ENCODE");
                header.put(key, Long.parseLong(value));
            }
            header.put("package", APP_PACKAGE).put("app_version", required(profile, "version_name"))
                    .put("app_version_minor", "").put("app_name", required(profile, "app_name"))
                    .put("channel", required(profile, "channel"))
                    .put("device_platform", required(profile, "device_platform"))
                    .put("os", "Android").put("os_version", required(profile, "os_version"))
                    .put("device_model", required(profile, "device_type"))
                    .put("device_brand", required(profile, "device_brand"))
                    .put("device_manufacturer", required(profile, "device_manufacturer"))
                    .put("cpu_abi", required(profile, "cpu_abi"))
                    .put("sdk_version_code", 403024451).put("sdk_target_version", 30)
                    .put("sdk_version", "4.3.2-rc.44.1-bugfix").put("sdk_flavor", "cnInner")
                    .put("git_hash", "30e8a4b").put("guest_mode", 0).put("not_request_sender", 1)
                    .put("release_build", "").put("cdid", seed.cdid()).put("clientudid", seed.installationId())
                    .put("openudid", digest(seed.installationId().getBytes(StandardCharsets.UTF_8)).substring(0, 16))
                    .put("req_id", seed.requestId());
            byte[] plain = new JSONObject().put("header", header).put("magic_tag", "ss_app_log")
                    .put("_gen_time", now).toString().getBytes(StandardCharsets.UTF_8);
            try {
                if (plain.length > MAX_BYTES) throw failure("ENCODE");
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                try (GZIPOutputStream gzip = new GZIPOutputStream(output)) { gzip.write(plain); }
                compressed = output.toByteArray();
            } finally { Arrays.fill(plain, (byte) 0); }
            byte[] encrypted;
            try { encrypted = encryptor.encrypt(compressed); }
            catch (RegistrationException error) { throw failure(error.code()); }
            catch (Exception | LinkageError error) { throw failure("NATIVE"); }
            if (encrypted == null || encrypted.length == 0 || encrypted.length > MAX_BYTES) throw failure("NATIVE");
            return encrypted;
        } catch (RegistrationException error) { throw failure(error.code()); }
        catch (JSONException | IOException | RuntimeException error) { throw failure("ENCODE"); }
        finally { if (compressed != null) Arrays.fill(compressed, (byte) 0); }
    }

    public static DeviceIdentityMigration.RegistrationResult parseResponse(int status, byte[] body)
            throws RegistrationException {
        if (status < 200 || status >= 300) throw failure("HTTP");
        if (body == null || body.length == 0 || body.length > MAX_BYTES) throw failure("RESPONSE");
        try {
            JSONObject response = new JSONObject(new String(body, StandardCharsets.UTF_8));
            if (response.has("code") && !"0".equals(String.valueOf(response.opt("code")))) throw failure("RESPONSE");
            Object device = response.opt("device_id_str"), install = response.opt("install_id_str");
            if (!(device instanceof String) || !(install instanceof String)
                    || !((String) device).matches("[1-9][0-9]{0,19}")
                    || !((String) install).matches("[1-9][0-9]{0,19}")) throw failure("IDS");
            return new DeviceIdentityMigration.RegistrationResult((String) device, (String) install);
        } catch (RegistrationException error) { throw failure(error.code()); }
        catch (JSONException | RuntimeException error) { throw failure("RESPONSE"); }
    }

    private static DeviceIdentityMigration.RegistrationResult register(Context context, DeviceIdentityMigration.Seed seed)
            throws RegistrationException {
        HttpURLConnection connection = null;
        byte[] request = null, response = null;
        try {
            request = encode(profile(context), seed, System.currentTimeMillis(), input -> encrypt(context, input));
            URL endpoint = new URL("https://log.snssdk.com/service/2/device_register/?req_id="
                    + URLEncoder.encode(seed.requestId(), "UTF-8") + "&tt_data=a");
            connection = (HttpURLConnection) endpoint.openConnection();
            connection.setRequestMethod("POST");
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(15000);
            connection.setUseCaches(false);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/octet-stream;tt-data=a");
            connection.setRequestProperty("User-Agent", userAgent(context));
            connection.setFixedLengthStreamingMode(request.length);
            try (OutputStream output = connection.getOutputStream()) { output.write(request); }
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) throw failure("HTTP");
            try (InputStream input = connection.getInputStream()) { response = readBounded(input); }
            return parseResponse(status, response);
        } catch (RegistrationException error) { throw failure(error.code()); }
        catch (IOException | RuntimeException error) { throw failure("NETWORK"); }
        finally {
            if (request != null) Arrays.fill(request, (byte) 0);
            if (response != null) Arrays.fill(response, (byte) 0);
            if (connection != null) connection.disconnect();
        }
    }

    private static synchronized byte[] encrypt(Context context, byte[] input) throws RegistrationException {
        boolean processIs64Bit = Process.is64Bit();
        try {
            if (!encryptorLoaded) {
                File library = new File(context.getApplicationInfo().nativeLibraryDir, "libEncryptor.so");
                if (!libraryIntegrityVerified(library, processIs64Bit)) throw failure("INTEGRITY");
                System.load(library.getAbsolutePath());
                encryptorLoaded = true;
            }
            return processIs64Bit
                    ? com.bytedance.frameworks.encryptor.EncryptorUtil.ttEncrypt(input, input.length)
                    : com.cmic.applog.encryptor.EncryptorUtil.ttEncrypt(input, input.length);
        } catch (RegistrationException error) { throw failure(error.code()); }
        catch (Exception | LinkageError error) { throw failure("NATIVE"); }
    }

    private static byte[] readBounded(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[2048];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (output.size() + count > MAX_BYTES) throw failure("RESPONSE");
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    private static String required(Map<String, String> profile, String key) throws RegistrationException {
        String value = profile.get(key);
        if (value == null || value.isEmpty() || value.length() > 256 || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0)
            throw failure("ENCODE");
        return value;
    }

    private static String platformString(String value) { return value == null || value.isEmpty() ? "unknown" : value; }
    private static String digest(byte[] input) throws IOException {
        try { return hex(MessageDigest.getInstance("SHA-256").digest(input)); }
        catch (java.security.NoSuchAlgorithmException error) { throw failure("ENCODE"); }
    }
    private static String hex(byte[] input) {
        char[] alphabet = "0123456789abcdef".toCharArray();
        StringBuilder result = new StringBuilder(input.length * 2);
        for (byte value : input) result.append(alphabet[(value >>> 4) & 15]).append(alphabet[value & 15]);
        return result.toString();
    }
    private static RegistrationException failure(String code) { return new RegistrationException(code); }
}
