package cn.hongguo.tv.account;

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
}
