package cn.hongguo.tv.account;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPInputStream;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class DeviceRegistrationTest {
    private static final String ARM64_SHA256 = "e8cdc23d52b38509342c8a84a16fe2b18e381064cd41435d166c6436cd9769ca";
    private static final String ARM32_SHA256 = "c1083dbde675d48fd84e9650a7d36b4c12b21b8ae534abfb745b8fc9621ee06e";

    @Test public void onlyTheVerifiedLibraryForTheActualProcessEnablesRegistration() {
        assertTrue(DeviceRegistration.runtimeAvailable(false, ARM32_SHA256));
        assertTrue(DeviceRegistration.runtimeAvailable(true, ARM64_SHA256));
        assertFalse(DeviceRegistration.runtimeAvailable(false, ARM64_SHA256));
        assertFalse(DeviceRegistration.runtimeAvailable(true, ARM32_SHA256));
        for (String invalid : new String[]{null, "", "unverified", ARM32_SHA256.toUpperCase(java.util.Locale.ROOT)}) {
            assertFalse(DeviceRegistration.runtimeAvailable(false, invalid));
            assertFalse(DeviceRegistration.runtimeAvailable(true, invalid));
        }
    }

    @Rule public TemporaryFolder files = new TemporaryFolder(new File("build"));

    @Test public void wrongArchitectureLibraryDoesNotReceiveARegistrarOrSpendBudget() throws Exception {
        assertPendingWithoutAttempts(false, ARM64_SHA256);
        assertPendingWithoutAttempts(true, ARM32_SHA256);
    }

    @Test public void missingLibraryDoesNotReceiveARegistrarOrSpendBudget() throws Exception {
        assertPendingWithoutAttempts(true, null);
        assertPendingWithoutAttempts(false, null);
    }

    @Test public void aVerifiedCodecForEitherAbiRegistersOnceAndReusesCommittedState() throws Exception {
        for (boolean process64 : new boolean[]{false, true}) {
            String librarySha256 = process64 ? ARM64_SHA256 : ARM32_SHA256;
            File stateFile = new File(files.newFolder(), "identity.json");
            AtomicInteger registrations = new AtomicInteger();
            for (int boot = 0; boot < 4; boot++) {
                DeviceIdentityMigration.FileStorage storage = new DeviceIdentityMigration.FileStorage(stateFile);
                DeviceIdentityMigration.Registrar raw = DeviceRegistration.runtimeAvailable(process64, librarySha256)
                        ? seed -> {
                            registrations.incrementAndGet();
                            return new DeviceIdentityMigration.RegistrationResult("33333333", "44444444");
                        } : null;
                DeviceIdentityMigration migration = new DeviceIdentityMigration(storage,
                        DeviceIdentity.withDiagnostics(raw, new String[1]), candidate -> true);
                assertNotNull(migration.ensureIdentity(null));
                assertEquals(1, registrations.get());
                try (DeviceIdentityMigration.Lease ignored = storage.lock()) {
                    DeviceIdentityMigration.Snapshot state = storage.load();
                    assertEquals(DeviceIdentityMigration.Phase.COMMITTED, state.phase());
                    assertEquals(1, state.registrationAttempts());
                }
            }
        }
    }

    private void assertPendingWithoutAttempts(boolean process64, String librarySha256) throws Exception {
        File stateFile = new File(files.newFolder(), "identity.json");
        DeviceIdentityMigration.Seed firstSeed = null;
        for (int boot = 0; boot < 4; boot++) {
            DeviceIdentityMigration.FileStorage storage = new DeviceIdentityMigration.FileStorage(stateFile);
            DeviceIdentityMigration.Registrar raw = DeviceRegistration.runtimeAvailable(process64, librarySha256)
                    ? seed -> { throw new AssertionError("Unavailable runtime must not register"); } : null;
            DeviceIdentityMigration.Registrar adapter = DeviceIdentity.withDiagnostics(raw, new String[1]);
            DeviceIdentityMigration migration = new DeviceIdentityMigration(storage, adapter,
                    candidate -> { throw new AssertionError("No candidate should be validated"); });
            try { migration.ensureIdentity(null); fail("Missing registrar must stay pending"); }
            catch (DeviceIdentityMigration.MigrationException expected) {
                assertEquals("REGISTRAR_UNAVAILABLE", expected.code());
            }
            assertNull(adapter);
            try (DeviceIdentityMigration.Lease ignored = storage.lock()) {
                DeviceIdentityMigration.Snapshot state = storage.load();
                assertEquals(0, state.registrationAttempts());
                assertEquals(DeviceIdentityMigration.Phase.PENDING, state.phase());
                assertNull(state.candidate());
                if (firstSeed == null) firstSeed = state.seed();
                assertTrue(firstSeed.installationId().equals(state.seed().installationId()));
            }
        }
    }

    @Test public void encryptorReceivesTheCompleteGzipBodyAndOnlyTheInstallationSeed() throws Exception {
        Map<String, String> profile = profile();
        profile.put("device_id", "11111111");
        profile.put("iid", "22222222");
        DeviceIdentityMigration.Seed seed = new DeviceIdentityMigration.Seed(
                "installation-fixture", "cdid-fixture", "request-fixture");
        byte[] encoded = DeviceRegistration.encode(profile, seed, 1797000000000L, input -> {
            ByteArrayOutputStream plain = new ByteArrayOutputStream();
            try (GZIPInputStream stream = new GZIPInputStream(new ByteArrayInputStream(input))) {
                byte[] buffer = new byte[512];
                int size;
                while ((size = stream.read(buffer)) != -1) plain.write(buffer, 0, size);
            }
            JSONObject payload = new JSONObject(plain.toString("UTF-8"));
            JSONObject header = payload.getJSONObject("header");
            assertEquals("ss_app_log", payload.getString("magic_tag"));
            assertEquals(1797000000000L, payload.getLong("_gen_time"));
            assertEquals(seed.installationId(), header.getString("clientudid"));
            assertEquals(seed.cdid(), header.getString("cdid"));
            assertEquals(seed.requestId(), header.getString("req_id"));
            assertEquals(8662, header.getInt("aid"));
            assertEquals(74732, header.getInt("version_code"));
            assertFalse(header.has("device_id"));
            assertFalse(header.has("iid"));
            assertFalse(header.has("install_id"));
            return new byte[]{1, 2, 3};
        });
        assertArrayEquals(new byte[]{1, 2, 3}, encoded);
    }

    @Test public void registrationRequiresASuccessfulHttpResponseAndTwoActualStringIds() throws Exception {
        DeviceIdentityMigration.RegistrationResult result = DeviceRegistration.parseResponse(200,
                new JSONObject().put("device_id_str", "33333333").put("install_id_str", "44444444")
                        .toString().getBytes("UTF-8"));
        assertEquals("33333333", result.deviceId());
        assertEquals("44444444", result.installId());
        for (int status : new int[]{199, 301, 403, 500}) {
            assertParseFailure("HTTP", status, new JSONObject().put("device_id_str", "33333333")
                    .put("install_id_str", "44444444").toString());
        }
        for (Object invalid : new Object[]{"", "0", "000", "unknown", "null", "-1", 33333333L, JSONObject.NULL}) {
            assertParseFailure("IDS", 200, new JSONObject().put("device_id_str", invalid)
                    .put("install_id_str", "44444444").toString());
            assertParseFailure("IDS", 200, new JSONObject().put("device_id_str", "33333333")
                    .put("install_id_str", invalid).toString());
        }
    }

    @Test public void failedOrMalformedRegistrationCannotBecomeASuccessfulCandidate() throws Exception {
        assertParseFailure("RESPONSE", 200, "not-json-fixture");
        assertParseFailure("RESPONSE", 200, "[]");
        for (Object code : new Object[]{403, "403", JSONObject.NULL, "invalid", 0.5}) {
            assertParseFailure("RESPONSE", 200, new JSONObject().put("code", code)
                    .put("device_id_str", "33333333").put("install_id_str", "44444444").toString());
        }
        assertParseFailure("IDS", 200, new JSONObject().put("code", 0).toString());
    }

    @Test public void nativeFailuresAndAdapterTextStayPrivate() throws Exception {
        DeviceIdentityMigration.Seed seed = new DeviceIdentityMigration.Seed(
                "installation-fixture", "cdid-fixture", "request-fixture");
        try {
            DeviceRegistration.encode(profile(), seed, 1797000000000L,
                    bytes -> { throw new java.io.IOException("fixture-private-native-material"); });
            fail("A failing native encoder must not produce a request");
        } catch (DeviceRegistration.RegistrationException failure) {
            assertEquals("NATIVE", failure.code());
            assertNull(failure.getCause());
            assertEquals(0, failure.getSuppressed().length);
            assertFalse(failure.getMessage().contains("fixture-private"));
        }
    }

    private static void assertParseFailure(String code, int status, String body) throws Exception {
        try {
            DeviceRegistration.parseResponse(status, body.getBytes("UTF-8"));
            fail("The registration response must be rejected");
        } catch (DeviceRegistration.RegistrationException failure) {
            assertEquals(code, failure.code());
            assertNull(failure.getCause());
            assertEquals(0, failure.getSuppressed().length);
        }
    }

    private static Map<String, String> profile() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("aid", "8662");
        values.put("channel", "vivo_8662_64");
        values.put("app_name", "novelread");
        values.put("version_name", "7.4.7.32");
        values.put("version_code", "74732");
        values.put("manifest_version_code", "74732");
        values.put("update_version_code", "74732");
        values.put("device_platform", "android");
        values.put("device_type", "fixture-model");
        values.put("device_brand", "fixture-brand");
        values.put("device_manufacturer", "fixture-maker");
        values.put("os_version", "12");
        values.put("os_api", "31");
        values.put("cpu_abi", "fixture-abi");
        return values;
    }
}
