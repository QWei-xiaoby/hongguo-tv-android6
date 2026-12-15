package cn.hongguo.tv.account;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

import static org.junit.Assert.*;

/** JVM boundary tests for committed-only publication vs active legacy fallback. */
public final class IdentityReadinessPolicyTest {
    private static final String[] COMMITTED = {
            "33333333", "44444444", "cdid-fixture", "normal-fixture", "cold-fixture"
    };

    @Test public void committedSnapshotIsPublishedWithoutLeakingMutableArrays() throws Exception {
        DeviceIdentity.Snapshot snapshot =
                DeviceIdentity.committedOrThrow(COMMITTED, true, "READY");
        assertTrue(snapshot.migrated());
        assertArrayEquals(COMMITTED, snapshot.tuple());
        COMMITTED[0] = "altered-fixture";
        assertEquals("33333333", snapshot.tuple()[0]);
    }

    @Test public void pendingLegacyTupleIsNeverReturnedAsCommitted() {
        for (String reason : new String[]{"PENDING_REGISTER", "LEGACY_VALIDATE",
                "LEGACY_REGISTER_RETRY_EXHAUSTED", "INITIALIZE", "PENDING", "MAIN_THREAD"}) {
            try {
                DeviceIdentity.committedOrThrow(COMMITTED, false, reason);
                fail("Uncommitted identity must not be returned for " + reason);
            } catch (DeviceIdentity.IdentityNotReadyException error) {
                assertEquals("设备身份初始化中，请重试", error.getMessage());
                assertEquals(reason, error.reason());
                assertTrue(error.retryable());
                assertNull(error.getCause());
                assertEquals(0, error.getSuppressed().length);
            }
        }
    }

    @Test public void missingOrMalformedTupleAlsoFailsClosedWithFixedDiagnostic() {
        String[][] tuples = {null, new String[0], new String[]{"1", "2"}};
        for (String[] tuple : tuples) {
            try {
                DeviceIdentity.committedOrThrow(tuple, true, "PENDING_STORAGE");
                fail("An incomplete snapshot cannot become search/playback identity");
            } catch (DeviceIdentity.IdentityNotReadyException error) {
                assertEquals("设备身份初始化中，请重试", error.getMessage());
                assertEquals("PENDING_STORAGE", error.reason());
            }
        }
        DeviceIdentity.IdentityNotReadyException sanitized =
                new DeviceIdentity.IdentityNotReadyException("fixture-private-token");
        assertEquals("PENDING", sanitized.reason());
        assertFalse(sanitized.getMessage().contains("fixture-private-token"));
        assertFalse(sanitized.getMessage().contains("token"));
    }

    @Test public void uncommittedLegacyIdentityStaysInMigrationStateOnly() throws Exception {
        DeviceIdentityMigration.Identity legacy =
                new DeviceIdentityMigration.Identity("11111111", "22222222", "legacy-runtime-fixture");
        AtomicReference<DeviceIdentityMigration.Snapshot> saved = new AtomicReference<>();
        DeviceIdentityMigration.Storage storage = new DeviceIdentityMigration.Storage() {
            @Override public DeviceIdentityMigration.Lease lock() { return () -> { }; }
            @Override public DeviceIdentityMigration.Snapshot load() { return saved.get(); }
            @Override public void save(DeviceIdentityMigration.Snapshot state) { saved.set(state); }
        };
        DeviceIdentityMigration migration = new DeviceIdentityMigration(storage,
                seed -> new DeviceIdentityMigration.RegistrationResult("33333333", "44444444"),
                candidate -> false,
                () -> new DeviceIdentityMigration.Seed(
                        "installation-runtime-fixture", "cdid-runtime-fixture", "request-runtime-fixture"));
        try {
            migration.ensureIdentity(legacy);
            fail("Unvalidated candidate must not commit");
        } catch (DeviceIdentityMigration.MigrationException failure) {
            assertEquals("VALIDATION_PENDING", failure.code());
        }
        DeviceIdentityMigration.Snapshot pending = saved.get();
        assertNotNull(pending);
        assertSame(legacy, pending.active());
        assertNotNull(pending.candidate());
        assertNull(pending.receipt());

        String[] legacyTuple = {legacy.deviceId(), legacy.installId(), legacy.cdid(), "", ""};
        try {
            DeviceIdentity.committedOrThrow(legacyTuple, false, "LEGACY_VALIDATE");
            fail("Legacy identity must not escape before commit");
        } catch (DeviceIdentity.IdentityNotReadyException failure) {
            assertEquals("LEGACY_VALIDATE", failure.reason());
            assertEquals("设备身份初始化中，请重试", failure.getMessage());
        }
    }
}
