package cn.hongguo.tv.ui;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.os.SystemClock;
import cn.hongguo.tv.account.Account;
import java.util.concurrent.FutureTask;

/** QA preconditions and durable cleanup for this suite's one local test identity. */
public final class QaAccountFixture {
    private QaAccountFixture() { }

    private static void isolated(Context context) {
        if (!"cn.hongguo.tv.qa".equals(context.getPackageName())
                && !"cn.hongguo.tv.offline.qa".equals(context.getPackageName())
                && !"cn.hongguo.tv.qa.livearm32.qa".equals(context.getPackageName())
                && !"cn.hongguo.tv.qa.livearm64.qa".equals(context.getPackageName()))
            throw new AssertionError("Account fixtures require the isolated QA application");
    }

    public static void requireAnonymous(Context context) {
        isolated(context);
        Account account = Account.load(context);
        if (account.loggedIn() || !account.cookie.isEmpty() || !account.token.isEmpty()
                || !account.uid.isEmpty() || !account.userName.isEmpty() || !account.mobile.isEmpty())
            throw new AssertionError("An existing QA account must remain untouched; use an empty QA user");
    }

    public static void saveSynthetic(Context context) {
        requireAnonymous(context);
        Account.save(context, "qa-local-fixture", "", "test-account", "验收账号", "");
    }

    /** Never clear a real or otherwise unfamiliar QA identity. commit waits for disk persistence. */
    public static void clearSynthetic(Context context) {
        isolated(context);
        synchronized (Account.class) {
            Account current = Account.load(context);
            boolean empty = current.cookie.isEmpty() && current.token.isEmpty() && current.uid.isEmpty()
                    && current.userName.isEmpty() && current.mobile.isEmpty();
            boolean ownedFixture = "qa-local-fixture".equals(current.cookie) && current.token.isEmpty()
                    && "test-account".equals(current.uid) && "验收账号".equals(current.userName)
                    && current.mobile.isEmpty();
            if (!empty && !ownedFixture)
                throw new AssertionError("Unrecognized QA account preserved; fixture cleanup refused");
            if (!context.getSharedPreferences("hg_account", Context.MODE_PRIVATE).edit().clear().commit())
                throw new AssertionError("Could not persist QA fixture cleanup");
        }
        requireAnonymous(context);
        if (!context.getSharedPreferences("hg_account", Context.MODE_PRIVATE).getAll().isEmpty())
            throw new AssertionError("QA fixture preference values remain after cleanup");
    }

    public static void finish(Instrumentation instrumentation, Activity activity) throws Exception {
        if (activity == null) return;
        FutureTask<Void> close = new FutureTask<>(() -> {
            if (!activity.isDestroyed()) activity.finish();
            return null;
        });
        instrumentation.runOnMainSync(close);
        close.get();
        long deadline = SystemClock.elapsedRealtime() + 10000;
        while (SystemClock.elapsedRealtime() < deadline) {
            FutureTask<Boolean> destroyed = new FutureTask<>(activity::isDestroyed);
            instrumentation.runOnMainSync(destroyed);
            if (destroyed.get()) return;
            SystemClock.sleep(20);
        }
        throw new AssertionError("QA activity was not destroyed before fixture cleanup");
    }
}
