package cn.hongguo.tv.ui;

import android.os.Bundle;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONObject;
import cn.hongguo.tv.account.Account;

/** Debug-only transport; production search workers and result handlers remain unchanged. */
public final class SearchFixtureActivity extends SearchActivity {
    public static final String SLOW_QUERY = "慢查询 A";
    public static final String FAST_QUERY = "成功查询 B";
    public static final String RETRY_QUERY = "再次查询";
    public static final String EMPTY_QUERY = "没有结果";
    public static final String SHAPES_QUERY = "多种剧集形状";
    public static final String MISSING_TABS_QUERY = "缺少搜索页";
    public static final String WRONG_TAB_QUERY = "不是剧集页";
    public static final String BROKEN_ROWS_QUERY = "损坏结果行";
    public static final String PARTIAL_QUERY = "保留有效结果";
    public static final String NUMERIC_QUERY = "123456";
    public static final String RESTRICTED_QUERY = "受限搜索";
    public static final String WEBSITE_QUERY = "官网降级搜索";
    public static final String WEBSITE_SUGGESTION_QUERY = "官网建议降级搜索";
    public static final String GRID_QUERY = "多列搜索卡片";
    public static final int GRID_COUNT = 20;
    public static final String GRID_LONG_TITLE = "多列搜索第一部：遥控器应该能读到完整的两行长标题而不是裁掉文字";
    public static final String RESULT_TITLE = "新查询的受控结果";
    public final CountDownLatch slowStarted = new CountDownLatch(1);
    public final CountDownLatch releaseSlow = new CountDownLatch(1);
    public final AtomicReference<Thread> slowThread = new AtomicReference<>();
    public final AtomicInteger retryRequests = new AtomicInteger();
    public final AtomicInteger totalRequests = new AtomicInteger();
    public final AtomicInteger restrictedRequests = new AtomicInteger();
    public boolean slowSuccess;
    public volatile boolean initializationPaused;

    @Override protected boolean searchInitializationPaused() { return initializationPaused; }

    @Override protected void onCreate(Bundle saved) {
        if (!getPackageName().endsWith(".qa")) throw new IllegalStateException("只允许独立 QA 测试包");
        if (Account.load(this).loggedIn()) throw new IllegalStateException("搜索 QA 需要未登录的独立测试包");
        super.onCreate(saved);
    }

    @Override protected JSONObject requestSearch(String query) throws Exception {
        totalRequests.incrementAndGet();
        if (SLOW_QUERY.equals(query)) {
            slowThread.set(Thread.currentThread());
            slowStarted.countDown();
            if (!releaseSlow.await(8, TimeUnit.SECONDS)) throw new IOException("受控搜索等待超时");
            if (!slowSuccess) return new JSONObject().put("code", 1099);
            return success("已结束页面的旧结果");
        }
        if (FAST_QUERY.equals(query)) return success(RESULT_TITLE);
        if (GRID_QUERY.equals(query)) return grid();
        if (EMPTY_QUERY.equals(query)) return new JSONObject().put("code", 0).put("search_tabs", new JSONArray());
        if (SHAPES_QUERY.equals(query)) return shapes();
        if (MISSING_TABS_QUERY.equals(query)) return new JSONObject().put("code", 0);
        if (WRONG_TAB_QUERY.equals(query)) return response(new JSONObject().put("tab_type", 11).put("data", new JSONArray()));
        if (BROKEN_ROWS_QUERY.equals(query)) return response(new JSONObject().put("tab_type", 29)
                .put("data", new JSONArray().put("invalid")));
        if (PARTIAL_QUERY.equals(query)) return response(new JSONObject().put("tab_type", 29)
                .put("data", new JSONArray().put("invalid").put(series("9913377000000000010", RESULT_TITLE))));
        if (NUMERIC_QUERY.equals(query)) return success(RESULT_TITLE);
        if (WEBSITE_QUERY.equals(query)) return success(RESULT_TITLE)
                .put("_tv_search_source", "official-web").put("_tv_search_complete", false)
                .put("_tv_mobile_error_code", 101144);
        if (WEBSITE_SUGGESTION_QUERY.equals(query)) return success(RESULT_TITLE)
                .put("_tv_search_source", "official-web-suggestion").put("_tv_search_limit", 8)
                .put("_tv_search_complete", false).put("_tv_mobile_error_code", 101144);
        if (RESTRICTED_QUERY.equals(query)) {
            if (restrictedRequests.incrementAndGet() == 1) return new JSONObject().put("code", 101144)
                    .put("message", "fixture-upstream-sensitive");
            return success(RESULT_TITLE);
        }
        if (RETRY_QUERY.equals(query)) {
            if (retryRequests.incrementAndGet() == 1) throw new IOException("受控网络错误");
            return success(RESULT_TITLE);
        }
        throw new IOException("未定义的受控查询");
    }

    private JSONObject success(String title) throws Exception {
        JSONObject series = series("9913377000000000001", title);
        JSONObject cell = new JSONObject().put("video_data", new JSONArray().put(series));
        JSONObject tab = new JSONObject().put("data", new JSONArray().put(cell));
        return response(tab);
    }

    private JSONObject shapes() throws Exception {
        JSONObject general = new JSONObject().put("tab_type", 11).put("data", new JSONArray()
                .put(series("9913377000000000002", "综合推荐不应出现")));
        JSONObject first = series("9913377000000000003", "数组作品");
        JSONArray rows = new JSONArray()
                .put(new JSONObject().put("book_id", "9913377000000000004").put("title", "普通小说不应出现"))
                .put(new JSONObject().put("video_data", new JSONArray().put(first).put(first)))
                .put(new JSONObject().put("video_data", series("9913377000000000005", "对象作品")))
                .put(new JSONObject().put("book_id", "9913377000000000006").put("video_detail", new JSONObject()
                        .put("episode_cnt", 31).put("series_title", "嵌套作品")))
                .put(new JSONObject().put("search_result_id", "9913377000000000007").put("video_detail", new JSONObject().put("episode_cnt", 12))
                        .put("search_high_light", new JSONObject().put("title", new JSONObject().put("text", "<em>高亮</em>作品"))))
                .put(series("invalid", "无效ID不应出现"));
        JSONObject drama = new JSONObject().put("tab_type", "29").put("data", rows);
        return new JSONObject().put("code", 0).put("search_tabs", new JSONArray().put(general).put(drama));
    }

    private JSONObject series(String id, String title) throws Exception {
        return new JSONObject().put("series_id", id).put("title", title).put("cover", "").put("episode_cnt", 12);
    }

    public static String gridId(int index) {
        return "9913377880000000" + String.format(java.util.Locale.US, "%02d", index + 1);
    }

    public static String gridTitle(int index) {
        return index == 0 ? GRID_LONG_TITLE : "多列搜索作品 " + (index + 1);
    }

    private JSONObject grid() throws Exception {
        JSONArray rows = new JSONArray();
        for (int index = 0; index < GRID_COUNT; index++) {
            rows.put(series(gridId(index), gridTitle(index)).put("episode_cnt", 30 + index));
        }
        return response(new JSONObject().put("tab_type", 29).put("data", rows));
    }

    private JSONObject response(JSONObject tab) throws Exception {
        return new JSONObject().put("code", 0).put("search_tabs", new JSONArray().put(tab));
    }
}
