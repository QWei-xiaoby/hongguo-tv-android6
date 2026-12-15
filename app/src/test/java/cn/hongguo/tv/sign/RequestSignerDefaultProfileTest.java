package cn.hongguo.tv.sign;

import org.junit.Test;

import static org.junit.Assert.*;

/** The native signer must not fall back to the retired 74732 profile. */
public final class RequestSignerDefaultProfileTest {
    @Test public void omittedVersionFieldsUseTheVerified73932Profile() {
        assertEquals("7.3.9.32", RequestSigner.versionOrDefault(null));
        assertEquals("7.3.9.32", RequestSigner.versionOrDefault(""));
        assertEquals(73932, RequestSigner.versionCodeOrDefault(null));
        assertEquals(73932, RequestSigner.versionCodeOrDefault(""));
        assertEquals(73932, RequestSigner.versionCodeOrDefault("not-a-number"));
        assertEquals("7.3.9.32", com.bytedance.mobsec.metasec.ml.MS.sVersion);
        assertEquals(73932, com.bytedance.mobsec.metasec.ml.MS.sVersionCode);
    }

    @Test public void explicitUrlVersionFieldsRemainAuthoritativeForDiagnostics() {
        assertEquals("7.4.7.32", RequestSigner.versionOrDefault("7.4.7.32"));
        assertEquals(74732, RequestSigner.versionCodeOrDefault("74732"));
    }
}
