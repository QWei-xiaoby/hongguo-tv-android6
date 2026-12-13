package cn.hongguo.tv.sign;

import com.bytedance.mobsec.metasec.ml.MS;
import org.junit.Test;
import static org.junit.Assert.*;

/** Java-side native callback ABI, with fixture data only and no library execution. */
public final class NativeSignerCallbackTest {
    @Test public void httpManagerCallbackKeepsItsActualHandle() {
        long saved = MS.sHttpManager;
        try {
            MS.sHttpManager = 0L;
            assertEquals(Boolean.TRUE, MS.b(33554433, 0, 42L, null, null));
            assertEquals(42L, MS.sHttpManager);
            assertTrue(MS.environmentFlags().get("httpManagerCallbackSeen"));
        } finally { MS.sHttpManager = saved; }
    }

    @Test public void zeroCallbackDoesNotReplaceAnExistingUsableHandle() {
        long saved = MS.sHttpManager;
        try {
            MS.sHttpManager = 42L;
            assertEquals(Boolean.TRUE, MS.b(33554433, 0, 0L, null, null));
            assertEquals(42L, MS.sHttpManager);
        } finally { MS.sHttpManager = saved; }
    }

    @Test public void missingCertificateIsObservedAndNotForged() {
        byte[] saved = MS.sCert;
        try {
            MS.sCert = null;
            assertNull(MS.b(16777218, 0, 0L, null, null));
            assertFalse(MS.environmentFlags().get("certificatePresent"));
            assertTrue(MS.environmentFlags().get("certificateRequested"));
            assertTrue(MS.environmentFlags().get("certificateMissingAtCallback"));
        } finally { MS.sCert = saved; }
    }

    @Test public void certificateCallbackPreservesTheHostSuppliedByteType() {
        byte[] saved = MS.sCert;
        try {
            byte[] fixtureBytes = new byte[]{0, 1, 2};
            MS.sCert = fixtureBytes;
            assertSame(fixtureBytes, MS.b(16777218, 0, 0L, null, null));
            assertTrue(MS.environmentFlags().get("certificateProvided"));
        } finally { MS.sCert = saved; }
    }

    @Test public void unrecognizedEnvironmentOperationsRemainUnsupported() {
        assertNull(MS.b(-1, 0, 0L, null, null));
    }
}
