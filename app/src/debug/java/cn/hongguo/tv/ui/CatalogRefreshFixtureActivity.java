package cn.hongguo.tv.ui;

import android.os.Bundle;
import cn.hongguo.tv.account.Account;
import cn.hongguo.tv.api.Api;
import cn.hongguo.tv.cache.CatalogRepository;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Controlled public catalog replies with the real worker, snapshot and renderer. */
public final class CatalogRefreshFixtureActivity extends MainActivity {
    public static final String OLD_ID = "9913377000000000311";
    public static final String HOT_ID = "9913377000000000312";
    public static final String EXTRA_DENSE = "dense";
    public final CountDownLatch started = new CountDownLatch(1);
    public final CountDownLatch release = new CountDownLatch(1);
    private List<Api.Series> denseRows = Collections.emptyList();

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
        if (getIntent().getBooleanExtra(EXTRA_DENSE, false)) {
            List<Api.Series> rows = new ArrayList<>();
            for (int i = 0; i < 18; i++) rows.add(denseSeries(i));
            denseRows = Collections.unmodifiableList(rows);
            CatalogRepository cache = new CatalogRepository(this);
            for (String order : new String[]{"hot_score", "online_time", "featured_hot"}) {
                cache.save(0, "", order, denseRows);
            }
        } else if (getIntent().getBooleanExtra("seed", true)) {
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
        if (!denseRows.isEmpty()) return browsePage(denseRows);
        waitForReply();
        return browsePage(Collections.emptyList());
    }

    @Override List<Api.Series> loadFeaturedCategory(int genre, String sort) throws IOException {
        if (!denseRows.isEmpty()) return denseRows;
        if ("hot_score".equals(sort)) return Collections.singletonList(series(HOT_ID));
        waitForReply();
        return Collections.emptyList();
    }

    private static Api.BrowsePage browsePage(List<Api.Series> rows) throws IOException {
        try {
            Constructor<Api.BrowsePage> constructor = Api.BrowsePage.class.getDeclaredConstructor(
                    List.class, int.class, boolean.class);
            constructor.setAccessible(true);
            return constructor.newInstance(rows, rows.size(), false);
        } catch (ReflectiveOperationException error) { throw new IOException("片单测试响应构造失败", error); }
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

    private static Api.Series denseSeries(int index) {
        Api.Series row = new Api.Series();
        row.seriesId = String.format(Locale.US, "9913380000000000%03d", index);
        row.title = index == 0
                ? "受控片单长标题：用于验证两行完整显示与信息密度"
                : "受控片单作品第" + (index + 1) + "部";
        row.episodeCount = 60 + index;
        return row;
    }
}
