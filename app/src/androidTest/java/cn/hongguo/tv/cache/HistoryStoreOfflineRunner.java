package cn.hongguo.tv.cache;

import android.app.Application;
import android.os.Bundle;
import android.os.StrictMode;
import android.test.InstrumentationTestRunner;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** SQLite-only test entry. Application startup and its remote workers never run. */
public final class HistoryStoreOfflineRunner extends InstrumentationTestRunner {
    private static final long STARTUP_TIMEOUT_SECONDS = 10L;
    private final CountDownLatch startupSuppressed = new CountDownLatch(1);

    @Override public void onCreate(Bundle arguments) {
        if (arguments == null || !HistoryStoreDeviceTest.class.getName().equals(arguments.getString("class")))
            throw new IllegalArgumentException("This runner accepts only the offline history fixture");
        super.onCreate(arguments);
    }

    @Override public void callApplicationOnCreate(Application application) {
        if (!"cn.hongguo.tv.qa".equals(application.getPackageName()))
            throw new IllegalStateException("Offline history fixtures require the isolated QA package");
        // The production Application starts identity registration. This runner
        // exercises only HistoryStore/ProgressContract and must not start it.
        startupSuppressed.countDown();
    }

    @Override public void onStart() {
        try {
            if (!startupSuppressed.await(STARTUP_TIMEOUT_SECONDS, TimeUnit.SECONDS))
                throw new IllegalStateException("Application startup was not isolated");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Offline history startup wait interrupted");
        }
        StrictMode.setThreadPolicy(new StrictMode.ThreadPolicy.Builder()
                .detectNetwork().penaltyDeathOnNetwork().build());
        Bundle evidence = new Bundle();
        evidence.putBoolean("applicationStartupSuppressed", true);
        evidence.putBoolean("testThreadNetworkForbidden", true);
        evidence.putString("offlineSuite", "history-sqlite");
        sendStatus(2, evidence);
        super.onStart();
    }
}
