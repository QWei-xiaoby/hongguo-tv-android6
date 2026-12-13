package cn.hongguo.tv.account;

import android.content.Context;
import android.os.Bundle;
import android.os.Process;
import android.test.InstrumentationTestCase;
import java.io.File;

/** The normal Application initializes exactly one anonymous QA installation. */
public final class DeviceIdentityLiveDeviceTest extends InstrumentationTestCase {
    public void testAnonymousInstallationCommitsAndPersistsWithoutRepeatingRegistration() throws Exception {
        Context context = getInstrumentation().getTargetContext();
        String pkg = context.getPackageName();
        assertTrue("Only explicit live QA targets are allowed",
                "cn.hongguo.tv.qa.livearm32.qa".equals(pkg)
                        || "cn.hongguo.tv.qa.livearm64.qa".equals(pkg));
        assertEquals("The live APK must use the requested process architecture",
                pkg.contains("livearm64"), Process.is64Bit());
        Account account = Account.load(context);
        assertFalse("No user account may be used", account.loggedIn());
        assertTrue("No session may be inherited", account.cookie.isEmpty() && account.token.isEmpty());
        assertTrue("Packaged registration library must be compatible", DeviceRegistration.isRuntimeAvailable(context));
        DeviceIdentity.Snapshot first = DeviceIdentity.awaitSnapshot(context);
        assertTrue("The normal initialization must commit after validation", first.migrated());
        String[] actual = first.tuple();
        DeviceIdentityMigration.FileStorage storage = new DeviceIdentityMigration.FileStorage(
                new File(context.getNoBackupFilesDir(), "installation-identity-v1.json"));
        DeviceIdentityMigration.Snapshot stored;
        try (DeviceIdentityMigration.Lease ignored = storage.lock()) { stored = storage.load(); }
        assertNotNull(stored);
        assertEquals(DeviceIdentityMigration.Phase.COMMITTED, stored.phase());
        assertEquals("Exactly one registration must be charged", 1, stored.registrationAttempts());
        assertTrue(actual[0].equals(stored.active().deviceId())
                && actual[1].equals(stored.active().installId()) && actual[2].equals(stored.active().cdid()));
        DeviceIdentityMigration.Identity restored = new DeviceIdentityMigration(storage,
                seed -> { throw new AssertionError("Committed data must not register again"); },
                candidate -> { throw new AssertionError("Committed data must not revalidate"); })
                .ensureIdentity(null);
        assertTrue(actual[0].equals(restored.deviceId()) && actual[1].equals(restored.installId()));
        actual[0] = "altered-fixture";
        assertFalse("Snapshot arrays must not alter the published identity",
                "altered-fixture".equals(DeviceIdentity.awaitSnapshot(context).tuple()[0]));
        Bundle evidence = new Bundle();
        evidence.putString("identityCheck", "committed-anonymous-installation");
        evidence.putInt("processBits", Process.is64Bit() ? 64 : 32);
        evidence.putInt("registrationAttempts", stored.registrationAttempts());
        evidence.putBoolean("durableReceipt", true);
        evidence.putBoolean("restartRestoresWithoutCallback", true);
        evidence.putBoolean("startupValidationOccurred",
                !"NOT_STARTED".equals(cn.hongguo.tv.api.Api.identityValidationStage()));
        evidence.putBoolean("startupSignerReady", cn.hongguo.tv.sign.RequestSigner.isReady());
        getInstrumentation().sendStatus(2, evidence);
    }
}
