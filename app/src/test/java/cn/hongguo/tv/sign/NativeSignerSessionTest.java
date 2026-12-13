package cn.hongguo.tv.sign;

import org.junit.Test;
import static org.junit.Assert.*;

public class NativeSignerSessionTest {
    @Test public void httpCallbackAloneIsEnoughAfterSuccessfulInitialization() {
        assertTrue(RequestSigner.hasUsableManager(true,0L,42L));
    }
    @Test public void featureHashManagerCannotStandInForTheHttpHeaderManager() {
        assertFalse(RequestSigner.hasUsableManager(true,42L,0L));
    }
    @Test public void initializedSdkWithNoHandleIsNotReady() {
        assertFalse(RequestSigner.hasUsableManager(true,0L,0L));
    }
    @Test public void failedInitializationCannotReuseStaleCallbackOrFallback() {
        assertFalse(RequestSigner.hasUsableManager(false,42L,42L));
        assertFalse(RequestSigner.hasUsableManager(false,0L,42L));
        assertFalse(RequestSigner.hasUsableManager(false,42L,0L));
    }
    @Test public void securityHeaderNamesAreCaseInsensitiveButStrict() {
        assertEquals("X-Argus",RequestSigner.canonicalSecurityHeader("x-argus"));
        assertEquals("X-Gorgon",RequestSigner.canonicalSecurityHeader("X-GORGON"));
        assertNull(RequestSigner.canonicalSecurityHeader("X-Argus-Other"));
        assertNull(RequestSigner.canonicalSecurityHeader(null));
    }
    @Test public void contextChangesForEachTupleComponentAndVersion() throws Exception {
        String[] tuple={"test-device","test-install","test-cdid"};
        String key=RequestSigner.contextKey("8662",tuple,"7.4.7.32",74732);
        assertEquals(key,RequestSigner.contextKey("8662",tuple.clone(),"7.4.7.32",74732));
        assertEquals(64,key.length());
        for(int index=0;index<tuple.length;index++){
            String[] changed=tuple.clone();changed[index]+="-changed";
            assertNotEquals(key,RequestSigner.contextKey("8662",changed,"7.4.7.32",74732));
        }
        assertNotEquals(key,RequestSigner.contextKey("8662",tuple,"7.4.8.32",74832));
        assertNotEquals(key,RequestSigner.contextKey("1967",tuple,"7.4.7.32",74732));
    }
}
