package cn.hongguo.tv.ui;

import android.os.Bundle;
import cn.hongguo.tv.account.Account;
import cn.hongguo.tv.api.Api;
import cn.hongguo.tv.cache.CatalogRepository;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Controlled public catalog replies with the real worker, snapshot and renderer. */
public final class CatalogRefreshFixtureActivity extends MainActivity {
    public static final String OLD_ID = "9913377000000000311";
    public static final String HOT_ID = "9913377000000000312";
    public final CountDownLatch started = new CountDownLatch(1);
    public final CountDownLatch release = new CountDownLatch(1);

    @Override public File getCacheDir() {
        File directory = new File(super.getCacheDir(), "qa-catalog-refresh");
        if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory())
            throw new IllegalStateException("受控片单缓存不可用");
        return directory;
    }

    @SuppressWarnings("unchecked")
    @Override protected void onCreate(Bundle saved) {
        if (!getPackageName().endsWith(".qa") || Account.load(this).loggedIn())
            throw new IllegalStateException("片单验收仅限独立访客 QA 包");
        boolean home = getIntent().getBooleanExtra("home", false);
        if (getIntent().getBooleanExtra("seed", true)) {
            CatalogRepository cache = new CatalogRepository(this);
            cache.save(0, "", "hot_score", Collections.singletonList(series(OLD_ID)));
            cache.save(0, "", "online_time", Collections.singletonList(series(OLD_ID)));
            cache.save(0, "", "featured_hot", Collections.singletonList(series(OLD_ID)));
        }
        getPreferences(0).edit().putLong("update_checked", System.currentTimeMillis()).commit();
        try {
            Field field = MainActivity.class.getDeclaredField("themeCache");
            field.setAccessible(true);
            ((Map<Integer, List<String[]>>) field.get(this)).put(0, Collections.emptyList());
        } catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
        Bundle initial = saved == null ? new Bundle() : new Bundle(saved);
        initial.putInt("page", home ? 0 : 1);
        super.onCreate(initial);
    }

    @Override Api.BrowsePage requestBrowse(int genre, String theme, String sort, int offset, int count)
            throws IOException {
        waitForReply();
        try {
            Constructor<Api.BrowsePage> constructor = Api.BrowsePage.class.getDeclaredConstructor(
                    List.class, int.class, boolean.class);
            constructor.setAccessible(true);
            return constructor.newInstance(Collections.emptyList(), 0, false);
        } catch (ReflectiveOperationException error) { throw new IOException("片单测试响应构造失败", error); }
    }

    @Override List<Api.Series> loadFeaturedCategory(int genre, String sort) throws IOException {
        if ("hot_score".equals(sort)) return Collections.singletonList(series(HOT_ID));
        waitForReply();
        return Collections.emptyList();
    }

    private void waitForReply() throws IOException {
        started.countDown();
        try {
            if (!release.await(60, TimeUnit.SECONDS)) throw new IOException("受控片单等待超时");
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IOException("受控片单请求取消", error);
        }
        if (getIntent().getBooleanExtra("fail", false)) throw new IOException("受控片单服务不可用");
    }

    private static Api.Series series(String id) {
        Api.Series row = new Api.Series();
        row.seriesId = id;
        row.title = "受控片单作品";
        row.episodeCount = 12;
        return row;
    }
}
