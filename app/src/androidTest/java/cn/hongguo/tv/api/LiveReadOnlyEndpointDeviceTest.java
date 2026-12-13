package cn.hongguo.tv.api;

import android.content.Context;
import android.os.Bundle;
import android.test.InstrumentationTestCase;
import cn.hongguo.tv.account.Account;
import cn.hongguo.tv.sign.RequestSigner;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Anonymous, read-only live requests. Status output contains labels, codes and counts only. */
public final class LiveReadOnlyEndpointDeviceTest extends InstrumentationTestCase {
    private static final String SERIES = "7663491547907755033";
    private static final String OTHER_SERIES = "7699859403758914622";
    private static final String VIDEO = "7663495632371321880";
    private static final String CATEGORY_PATH = "/reading/distribution/category/landpage/v";
    private static final int PAGE_SIZE = 18;
    private Context context;
    private Api api;

    @Override protected void setUp() throws Exception {
        super.setUp();
        context = getInstrumentation().getTargetContext();
        anonymous();
        RequestSigner.bind(context);
        api = new Api(context);
    }

    private void anonymous() {
        assertTrue("Only the isolated QA package may run live endpoint checks",
                context.getPackageName().endsWith(".qa"));
        Account account = Account.load(context);
        assertFalse("Existing accounts are never cleared by this test", account.loggedIn());
        assertTrue("Live reads require an empty QA session", account.cookie.isEmpty() && account.token.isEmpty());
    }

    private void status(String endpoint, int businessCode, int count, boolean present,
                        boolean continuation) {
        Bundle report = new Bundle();
        report.putString("endpointCheck", endpoint);
        report.putInt("businessCode", businessCode);
        report.putInt("itemCount", count);
        report.putBoolean("structurePresent", present);
        report.putBoolean("continuation", continuation);
        getInstrumentation().sendStatus(2, report);
    }

    private static int code(JSONObject response) {
        return response == null ? -1 : response.optInt("code", response.optInt("status_code", -1));
    }

    private interface Checked { void run() throws Exception; }

    /** Continue independent checks after one upstream route fails, without printing response data. */
    private void attempt(String label, List<String> failures, Checked check) {
        try { anonymous(); check.run(); }
        catch (Exception | AssertionError failure) {
            Throwable cause = failure instanceof InvocationTargetException
                    && failure.getCause() != null ? failure.getCause() : failure;
            Bundle report = new Bundle();
            report.putString("endpointCheck", label);
            report.putString("failureType", cause.getClass().getSimpleName());
            getInstrumentation().sendStatus(2, report);
            failures.add(label);
        }
    }

    private void complete(List<String> failures) {
        assertTrue("Live endpoint checks failed: " + String.join(",", failures), failures.isEmpty());
        anonymous();
    }

    private JSONObject request(String method, String path, Object input) throws Exception {
        anonymous();
        Method invoke = Api.class.getDeclaredMethod(method, String.class,
                "get".equals(method) ? Map.class : String.class);
        invoke.setAccessible(true);
        return (JSONObject) invoke.invoke(api, path, input);
    }

    public void testDefaultFeedEndpoint() {
        List<String> failures = new ArrayList<>();
        attempt("feed-default", failures, () -> {
            JSONObject response = api.feed();
            JSONObject data = response.optJSONObject("data");
            JSONArray tabs = data == null ? null : data.optJSONArray("tab_item");
            status("feed-default", code(response), tabs == null ? 0 : tabs.length(), tabs != null, false);
            assertEquals("Default feed business response failed", 0, code(response));
            assertNotNull("Default feed omitted its tab structure", tabs);
            assertTrue("Default feed returned no tabs", tabs.length() > 0);
        });
        complete(failures);
    }

    public void testSessionFeedFirstPageAndContinuation() {
        List<String> failures = new ArrayList<>();
        attempt("feed-session", failures, () -> {
            Api.FeedPage first = api.feed("", 0);
            // The public overload does not expose a business code. A raw request
            // verifies that contract separately rather than inferring code=0.
            Map<String,String> query = new LinkedHashMap<>();
            query.put("tab_type", "26"); query.put("tab_index", "0");
            query.put("offset", "0"); query.put("stream_count", "20");
            query.put("client_req_type", "2"); query.put("client_template", "2");
            query.put("screen_width_px", "1350");
            JSONObject response = request("get", "/reading/bookapi/bookmall/tab/v", query);
            JSONObject data = response.optJSONObject("data");
            JSONArray tabs = data == null ? null : data.optJSONArray("tab_item");
            status("feed-session-first", code(response), first.items.size(), tabs != null, first.hasMore);
            assertEquals("Session feed business response failed", 0, code(response));
            assertNotNull("Session feed omitted its tab structure", tabs);
            assertFalse("Session feed parser returned no entries", first.items.isEmpty());
            validate(first.items);
            if (first.hasMore) {
                assertTrue("Session feed cursor did not advance", first.offset > 0);
                assertFalse("Session feed omitted its continuation session", first.session.isEmpty());
                Api.FeedPage next = api.feed(first.session, first.offset);
                status("feed-session-next", -1, next.items.size(), true, next.hasMore);
                assertFalse("Session feed continuation returned no entries", next.items.isEmpty());
                validate(next.items);
                assertTrue("Session feed continuation did not advance", next.offset > first.offset || !next.hasMore);
                assertTrue("Session feed repeated every item from its first page", novel(first.items, next.items) > 0);
            }
        });
        complete(failures);
    }

    public void testShortPlaySelectorsAndBrowsePaging() { category(0); }
    public void testComicSelectorsAndBrowsePaging() { category(1); }
    public void testAiSelectorsAndBrowsePaging() { category(2); }

    private void category(int genre) {
        List<String> failures = new ArrayList<>();
        String label = "category-" + genre;
        attempt(label + "-selectors", failures, () -> {
            JSONObject response = request("post", CATEGORY_PATH, categoryBody(genre, "", "", 0, 1, true));
            JSONObject data = response.optJSONObject("data");
            JSONArray rows = data == null ? null : data.optJSONArray("selector_rows");
            status(label + "-selectors", code(response), rows == null ? 0 : rows.length(), rows != null, false);
            assertEquals("Selector panel business response failed", 0, code(response));
            assertNotNull("Selector panel omitted its rows", rows);
            assertTrue("Selector panel returned no rows", rows.length() > 0);
            List<String[]> themes = api.themes(genre);
            int offered = 0;
            for (int index = 0; index < rows.length(); index++) {
                JSONObject row = rows.optJSONObject(index);
                JSONArray choices = row == null ? null : row.optJSONArray("items");
                if (row != null && "category_dim_theme".equals(row.optString("type")) && choices != null)
                    for (int choice = 0; choice < choices.length(); choice++) {
                        JSONObject item = choices.optJSONObject(choice);
                        if (item != null && !item.optString("show_name").isEmpty()
                                && !item.optString("selector_item_id").isEmpty()) offered++;
                    }
            }
            status(label + "-themes-parser", -1, themes.size(), !themes.isEmpty(), false);
            assertFalse("Theme parser lost its all-items entry", themes.isEmpty());
            if (offered > 0) assertTrue("Theme parser omitted dynamic choices", themes.size() > 1);
            if (themes.size() > 1) {
                Api.BrowsePage filtered = api.browse(genre, themes.get(1)[1], "hot_score", 0, PAGE_SIZE);
                status(label + "-theme-filter", -1, filtered.items.size(), true, filtered.hasMore);
                validate(filtered.items);
            }
        });
        for (String sort : new String[]{"hot_score", "online_time", "hot_collect"}) {
            String sortLabel = label + "-" + sort;
            attempt(sortLabel, failures, () -> {
                JSONObject raw = request("post", CATEGORY_PATH,
                        categoryBody(genre, "", sort, 0, PAGE_SIZE, false));
                JSONObject data = raw.optJSONObject("data");
                JSONArray rows = data == null ? null : data.optJSONArray("video_data");
                status(sortLabel + "-raw", code(raw), rows == null ? 0 : rows.length(), rows != null, false);
                assertEquals("Browse business response failed", 0, code(raw));
                assertNotNull("Browse omitted its item array", rows);
                Api.BrowsePage first = api.browse(genre, "", sort, 0, PAGE_SIZE);
                status(sortLabel + "-first", -1, first.items.size(), true, first.hasMore);
                assertFalse("An unfiltered browse category returned no entries", first.items.isEmpty());
                validate(first.items);
                if (first.hasMore) {
                    assertTrue("Browse cursor did not advance", first.nextOffset > 0);
                    Api.BrowsePage next = api.browse(genre, "", sort, first.nextOffset, PAGE_SIZE);
                    status(sortLabel + "-next", -1, next.items.size(), true, next.hasMore);
                    validate(next.items);
                    assertTrue("Browse continuation did not advance", next.nextOffset > first.nextOffset || !next.hasMore);
                    assertTrue("Browse repeated every item from its first page", novel(first.items, next.items) > 0);
                }
            });
        }
        complete(failures);
    }

    private static String categoryBody(int genre, String theme, String sort, int offset,
                                       int count, boolean selector) throws Exception {
        String[] selected = Api.GENRES[genre];
        JSONObject filters = new JSONObject();
        for (String dimension : new String[]{"category_dim_epoch", "online_time", "gender", "category_dim_role"})
            filters.put(dimension, new JSONArray());
        filters.put("genre", new JSONArray().put(selected[2]));
        filters.put("sort", sort.isEmpty() ? new JSONArray() : new JSONArray().put(sort));
        filters.put("category_dim_theme", theme.isEmpty() ? new JSONArray() : new JSONArray().put(theme));
        return new JSONObject().put("filter_ids", "").put("req_scene", selected[1])
                .put("offset", offset).put("limit", count).put("need_selector_panel", selector)
                .put("req_type", selector ? "default" : "only_content").put("client_req_type", 3)
                .put("select_items", filters).put("session_id", "").toString();
    }

    public void testEpisodeDetailAndBatchMetadata() {
        List<String> failures = new ArrayList<>();
        attempt("episode-detail", failures, () -> {
            JSONObject response = api.episodes(SERIES);
            JSONArray episodes = Api.parseEpisodes(response, SERIES);
            status("episode-detail", code(response), episodes.length(), response.optJSONObject("data") != null, false);
            assertEquals("Episode detail business response failed", 0, code(response));
            assertTrue("Episode detail returned no playable entries", episodes.length() > 0);
            for (int index = 0; index < episodes.length(); index++) {
                JSONObject row = episodes.getJSONObject(index);
                assertTrue("Episode detail returned an invalid video identifier", row.optString("vid").matches("[0-9]{8,24}"));
                assertTrue("Episode detail returned an invalid episode number", row.optInt("num") > 0);
            }
        });
        attempt("series-metadata-batch", failures, () -> {
            Map<String,Api.SeriesMeta> metadata = api.seriesMeta(Arrays.asList(SERIES, OTHER_SERIES));
            status("series-metadata-batch", -1, metadata.size(), !metadata.isEmpty(), false);
            assertEquals("Batch metadata omitted a requested series", 2, metadata.size());
            for (Api.SeriesMeta row : metadata.values()) {
                assertTrue("Batch metadata returned an invalid identifier", row.seriesId.matches("[0-9]{8,24}"));
                assertFalse("Batch metadata omitted a title", row.title.isEmpty());
                assertTrue("Batch metadata omitted its episode count", row.episodeCount > 0);
            }
        });
        complete(failures);
    }

    public void testPlayerBucketVideoModelRouteIndependently() {
        model("model-player-bucket", "/novel/player/multi_video_model/player/v1", true);
    }

    public void testPlainBatchVideoModelRouteIndependently() {
        model("model-plain-batch", "/novel/player/multi_video_model/v1/", false);
    }

    private void model(String label, String path, boolean bucket) {
        List<String> failures = new ArrayList<>();
        attempt(label, failures, () -> verifyModel(label, request("post", path, modelBody(bucket))));
        complete(failures);
    }

    public void testLegacyGetVideoModelRouteIndependently() {
        List<String> failures = new ArrayList<>();
        attempt("model-legacy-get", failures, () -> {
            Map<String,String> query = new LinkedHashMap<>();
            query.put("video_id", VIDEO); query.put("need_all_video_definition", "1");
            verifyModel("model-legacy-get", request("get", "/reading/bookapi/video_tab/video_model/v1/", query));
        });
        complete(failures);
    }

    private void verifyModel(String label, JSONObject response) {
        JSONObject model = Api.findVideoModel(response, VIDEO);
        JSONArray tracks = model == null ? null : model.optJSONArray("video_list");
        status(label, code(response), tracks == null ? 0 : tracks.length(), model != null, false);
        assertEquals("Video model business response failed", 0, code(response));
        assertNotNull("Video model route returned no production-readable model", model);
        assertNotNull("Video model omitted its rendition array", tracks);
        assertTrue("Video model route returned no renditions", tracks.length() > 0);
    }

    private static String modelBody(boolean bucket) throws Exception {
        JSONObject options = new JSONObject().put("detail_page_version", 0).put("device_level", 3)
                .put("disable_digg_stat", false).put("disable_video_relate_book", false)
                .put("need_all_video_definition", true).put("need_mp4_align", false)
                .put("use_os_player", false).put("use_server_dns", false).put("video_platform", 1024);
        JSONObject body = new JSONObject().put("biz_param", options).put("mixed_video_id_map",
                new JSONObject().put(bucket ? "1004" : "1", new JSONArray().put(VIDEO)));
        if (bucket) body.put("dr_scene", "player");
        return body.toString();
    }

    public void testOfficialFeaturedWebsiteForEveryTvGenre() {
        List<String> failures = new ArrayList<>();
        for (int genre = 0; genre < Api.GENRES.length; genre++) {
            final int selected = genre;
            String label = "featured-website-" + selected;
            attempt(label, failures, () -> {
                List<Api.Series> items = FeaturedCatalog.officialHot(selected);
                status(label, -1, items.size(), true, false);
                assertFalse("Official featured website returned no entries", items.isEmpty());
                validate(items);
            });
        }
        complete(failures);
    }

    private void validate(List<Api.Series> items) {
        Set<String> identifiers = new HashSet<>();
        for (Api.Series series : items) {
            assertTrue("A public catalog returned an invalid identifier", series.seriesId.matches("[0-9]{8,24}"));
            assertFalse("A public catalog returned an empty title", series.title.isEmpty());
            assertTrue("A public catalog repeated an identifier", identifiers.add(series.seriesId));
        }
    }

    private static int novel(List<Api.Series> previous, List<Api.Series> next) {
        Set<String> seen = new HashSet<>();
        for (Api.Series series : previous) seen.add(series.seriesId);
        int count = 0;
        for (Api.Series series : next) if (!seen.contains(series.seriesId)) count++;
        return count;
    }
}
