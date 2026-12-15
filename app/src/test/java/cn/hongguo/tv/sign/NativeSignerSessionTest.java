package cn.hongguo.tv.sign;

import cn.hongguo.tv.account.DeviceIdentityMigration;
import java.util.concurrent.atomic.AtomicReference;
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

    @Test public void committedCandidateUsesTheSameSigningContextAndLegacyDoesNot() throws Exception {
        DeviceIdentityMigration.Identity legacy =
                new DeviceIdentityMigration.Identity("11111111", "22222222", "legacy-context-fixture");
        AtomicReference<DeviceIdentityMigration.Snapshot> saved = new AtomicReference<>();
        AtomicReference<DeviceIdentityMigration.Identity> validated = new AtomicReference<>();
        DeviceIdentityMigration.Storage storage = new DeviceIdentityMigration.Storage() {
            @Override public DeviceIdentityMigration.Lease lock() { return () -> { }; }
            @Override public DeviceIdentityMigration.Snapshot load() { return saved.get(); }
            @Override public void save(DeviceIdentityMigration.Snapshot state) { saved.set(state); }
        };
        DeviceIdentityMigration migration = new DeviceIdentityMigration(storage,
                seed -> new DeviceIdentityMigration.RegistrationResult("33333333", "44444444"),
                candidate -> { validated.set(candidate); return true; },
                () -> new DeviceIdentityMigration.Seed(
                        "installation-context-fixture", "cdid-context-fixture", "request-context-fixture"));

        DeviceIdentityMigration.Identity committed = migration.ensureIdentity(legacy);
        DeviceIdentityMigration.Identity candidate = validated.get();
        assertNotNull(candidate);
        assertNotNull(saved.get().receipt());
        assertEquals(DeviceIdentityMigration.Phase.COMMITTED, saved.get().phase());
        assertEquals(1, saved.get().registrationAttempts());

        String[] candidateTuple = {
                candidate.deviceId(), candidate.installId(), candidate.cdid()
        };
        String[] committedTuple = {
                committed.deviceId(), committed.installId(), committed.cdid()
        };
        String[] legacyTuple = {
                legacy.deviceId(), legacy.installId(), legacy.cdid()
        };
        String candidateKey = RequestSigner.contextKey(
                "8662", candidateTuple, "7.3.9.32", 73932);
        String committedKey = RequestSigner.contextKey(
                "8662", committedTuple, "7.3.9.32", 73932);
        String legacyKey = RequestSigner.contextKey(
                "8662", legacyTuple, "7.3.9.32", 73932);

        assertEquals(candidateKey, committedKey);
        assertNotEquals(candidateKey, legacyKey);
    }

    @Test public void readySignerRejectsAnotherContextWithoutSecondInitialization() throws Exception {
        String[] readyTuple = {"ready-device", "ready-install", "ready-cdid"};
        String[] otherTuple = {"other-device", "other-install", "other-cdid"};
        String readyKey = RequestSigner.contextKey("8662", readyTuple, "7.3.9.32", 73932);
        String otherKey = RequestSigner.contextKey("8662", otherTuple, "7.3.9.32", 73932);
        int[] nativeInitializations = {0};

        RequestSigner.ContextAction first =
                RequestSigner.contextAction("", readyKey, false);
        assertEquals(RequestSigner.ContextAction.INITIALIZE, first);
        if (first == RequestSigner.ContextAction.INITIALIZE) nativeInitializations[0]++;

        assertEquals(RequestSigner.ContextAction.REUSE,
                RequestSigner.contextAction(readyKey, readyKey, true));
        assertEquals(RequestSigner.ContextAction.BLOCK,
                RequestSigner.contextAction(readyKey, otherKey, true));
        assertEquals("A ready native session must initialize exactly once", 1, nativeInitializations[0]);

        RequestSigner.SigningException failure =
                new RequestSigner.SigningException("CONTEXT_SWITCH");
        assertEquals("CONTEXT_SWITCH", failure.getCode());
        assertEquals("播放组件上下文已锁定，请重启应用", failure.getMessage());
    }
}
