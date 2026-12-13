package cn.hongguo.tv.ui;

import android.content.Intent;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import cn.hongguo.tv.account.Account;
import cn.hongguo.tv.cache.CatalogRepository;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** Successful empty responses replace snapshots; transport failures preserve them. */
public final class CatalogRefreshDeviceTest extends InstrumentationTestCase {
    private CatalogRefreshFixtureActivity activity;

    public void testBrowseEmptySuccessRemovesCachedCards() throws Exception {
        open(false, false, true);
        assertNotNull("请求前未显示旧片单", onUi(() -> card("browse")));
        activity.release.countDown();
        awaitText("这个分类暂时没有内容，试试其他题材。");
        assertNull("成功空响应仍展示过期片单", onUi(() -> card("browse")));
    }

    public void testBrowseEmptySnapshotDoesNotReturnAfterOfflineRestart() throws Exception {
        open(false, false, true);
        activity.release.countDown();
        awaitText("这个分类暂时没有内容，试试其他题材。");
        assertTrue("成功空响应没有替换片单快照",
                new CatalogRepository(activity).cached(0, "", "hot_score").isEmpty());
        closeActivity();
        open(false, true, false);
        activity.release.countDown();
        awaitText("片单暂时加载失败，按下方重试。");
        assertNull("离线重开复活了已被空响应替换的片单", onUi(() -> card("browse")));
    }

    public void testBrowseFailureKeepsCachedCards() throws Exception {
        open(false, true, true);
        activity.release.countDown();
        awaitText("暂时无法刷新，已保留当前片单。");
        assertNotNull("失败响应清空了可用片单", onUi(() -> card("browse")));
        assertFalse(new CatalogRepository(activity).cached(0, "", "hot_score").isEmpty());
    }

    public void testHomeEmptyFreshReplyRemovesOnlyStaleFreshRail() throws Exception {
        open(true, false, true);
        assertNotNull("请求前未显示旧上新栏", onUi(() -> card("online_time")));
        activity.release.countDown();
        awaitUi("首页回复未完成", () -> pendingRails() == 0);
        assertNull("成功空响应仍展示过期上新栏", onUi(() -> card("online_time")));
        assertNotNull("清空上新栏误删健康热播栏", onUi(() -> activity.getWindow().getDecorView()
                .findViewWithTag("series:" + CatalogRefreshFixtureActivity.HOT_ID + ":hot_score")));
        assertTrue("成功空响应没有替换上新快照",
                new CatalogRepository(activity).cached(0, "", "online_time").isEmpty());
    }

    public void testHomeFreshFailureKeepsCachedFreshRail() throws Exception {
        open(true, true, true);
        activity.release.countDown();
        awaitUi("首页回复未完成", () -> pendingRails() == 0);
        assertNotNull("上新读取失败清空了旧片单", onUi(() -> card("online_time")));
        assertFalse(new CatalogRepository(activity).cached(0, "", "online_time").isEmpty());
    }

    private void open(boolean home, boolean fail, boolean seed) throws Exception {
        assertTrue(getInstrumentation().getTargetContext().getPackageName().endsWith(".qa"));
        assertFalse(Account.load(getInstrumentation().getTargetContext()).loggedIn());
        activity = (CatalogRefreshFixtureActivity) getInstrumentation().startActivitySync(
                new Intent(getInstrumentation().getTargetContext(), CatalogRefreshFixtureActivity.class)
                        .putExtra("home", home).putExtra("fail", fail).putExtra("seed", seed)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        assertTrue("片单请求未启动", activity.started.await(5, TimeUnit.SECONDS));
        getInstrumentation().waitForIdleSync();
    }

    private View card(String section) {
        return activity.getWindow().getDecorView().findViewWithTag(
                "series:" + CatalogRefreshFixtureActivity.OLD_ID + ":" + section);
    }

    private int pendingRails() throws Exception {
        java.lang.reflect.Field field = MainActivity.class.getDeclaredField("pendingHomeRails");
        field.setAccessible(true);
        return field.getInt(activity);
    }

    private void awaitText(String text) throws Exception {
        awaitUi("片单状态未显示：" + text, () -> hasText(activity.getWindow().getDecorView(), text));
    }

    private static boolean hasText(View view, String text) {
        if (view instanceof TextView && text.contentEquals(((TextView) view).getText())) return true;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++)
                if (hasText(group.getChildAt(index), text)) return true;
        }
        return false;
    }

    private <T> T onUi(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        getInstrumentation().runOnMainSync(task);
        return task.get();
    }

    private void awaitUi(String description, Callable<Boolean> condition) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + 6000;
        do {
            if (onUi(condition)) return;
            SystemClock.sleep(25);
        } while (SystemClock.elapsedRealtime() < deadline);
        fail(description);
    }

    private void closeActivity() throws Exception {
        if (activity == null) return;
        activity.release.countDown();
        onUi(() -> { activity.finish(); return null; });
        awaitUi("片单验收页面没有销毁", activity::isDestroyed);
        activity = null;
    }

    @Override protected void tearDown() throws Exception {
        try { closeActivity(); }
        finally { super.tearDown(); }
    }
}
