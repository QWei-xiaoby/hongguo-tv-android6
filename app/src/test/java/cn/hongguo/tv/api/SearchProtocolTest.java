package cn.hongguo.tv.api;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.io.IOException;
import java.util.Map;
import static org.junit.Assert.*;

public class SearchProtocolTest {
    private static JSONObject response(JSONObject... tabs) throws Exception {
        JSONArray values = new JSONArray();
        for (JSONObject tab : tabs) values.put(tab);
        return new JSONObject().put("code", 0).put("search_tabs", values);
    }
    private static JSONObject tab(Object type, JSONArray rows) throws Exception {
        JSONObject tab = new JSONObject().put("data", rows);
        if (type != null) tab.put("tab_type", type);
        return tab;
    }
    private static JSONObject series(String id, String title) throws Exception {
        return new JSONObject().put("series_id", id).put("title", title);
    }

    @Test public void requestPinsDramaAndCarriesAllNativePaginationFields() {
        Map<String, String> first = SearchProtocol.query(" 合成查询 ", "", "", "");
        assertEquals("合成查询", first.get("query"));
        assertEquals("feed", first.get("tab_name"));
        assertEquals("29", first.get("tab_type"));
        assertEquals("false", first.get("use_correct"));
        assertEquals("0", first.get("offset"));
        assertFalse(first.containsKey("passback"));
        assertFalse(first.containsKey("search_id"));
        Map<String, String> next = SearchProtocol.query("合成查询", "8", "opaque+/=", "request-2");
        assertEquals("8", next.get("offset"));
        assertEquals("opaque+/=", next.get("passback"));
        assertEquals("request-2", next.get("search_id"));
    }

    @Test public void dramaTabIsSelectedEvenAfterComprehensiveRecommendations() throws Exception {
        JSONObject general = tab(11, new JSONArray().put(series("12345678", "无关推荐")));
        JSONObject drama = tab("29", new JSONArray().put(series("23456789", "目标作品")));
        SearchProtocol.Page page = SearchProtocol.page(response(general, drama));
        assertEquals(1, page.items.size());
        assertEquals("23456789", page.items.get(0).seriesId);
        assertEquals("目标作品", page.items.get(0).title);
    }

    @Test public void acceptsArraysObjectsNestedMetadataAndHighlightedTitlesWithoutNovels() throws Exception {
        JSONArray rows = new JSONArray()
                .put(new JSONObject().put("book_id", "98765432").put("title", "普通小说"))
                .put(new JSONObject().put("video_data", new JSONArray().put(series("12345678", "数组作品"))))
                .put(new JSONObject().put("video_data", series("23456789", "对象作品")))
                .put(new JSONObject().put("book_id", "34567890").put("video_detail", new JSONObject()
                        .put("episode_cnt", 31).put("series_title", "嵌套作品").put("series_cover", "https://fixture.invalid/poster.png")
                        .put("series_intro", "合成剧情")))
                .put(new JSONObject().put("search_result_id", "45678901").put("video_detail", new JSONObject().put("episode_cnt", 21))
                        .put("search_high_light", new JSONObject().put("title", new JSONObject().put("text", "<em>高亮</em>作品"))));
        SearchProtocol.Page page = SearchProtocol.page(response(tab(29, rows)));
        assertEquals(4, page.items.size());
        assertEquals("34567890", page.items.get(2).seriesId);
        assertEquals(31, page.items.get(2).episodeCount);
        assertEquals("https://fixture.invalid/poster.png", page.items.get(2).cover);
        assertEquals("合成剧情", page.items.get(2).intro);
        assertEquals("高亮作品", page.items.get(3).title);
        for (Api.Series item : page.items) assertNotEquals("98765432", item.seriesId);
        assertTrue(page.complete);
    }

    @Test public void invalidIdsAndDuplicateWrappersCannotCreateUnplayableResults() throws Exception {
        JSONObject valid = series("12345678", "有效作品");
        JSONObject wrapper = new JSONObject().put("series_id", "12345678").put("title", "重复外壳")
                .put("video_data", new JSONArray().put(valid).put(valid));
        JSONArray rows = new JSONArray().put(wrapper).put(series("invalid", "错误ID"))
                .put(series("1234567", "过短ID")).put(series("23456789", "<b></b>"));
        SearchProtocol.Page page = SearchProtocol.page(response(tab(29, rows)));
        assertEquals(1, page.items.size());
        assertEquals("有效作品", page.items.get(0).title);
    }

    @Test public void validEmptyResultsAreDistinctFromUnavailableResponses() throws Exception {
        assertTrue(SearchProtocol.page(response()).items.isEmpty());
        assertTrue(SearchProtocol.page(response(tab(29, new JSONArray()))).items.isEmpty());
        assertTrue(SearchProtocol.page(response(tab(null, new JSONArray()))).items.isEmpty());
        for (JSONObject malformed : new JSONObject[]{null, new JSONObject(), new JSONObject().put("code", 1099),
                response(tab(11, new JSONArray())), response(tab(29, new JSONArray()), tab("29", new JSONArray())),
                response(tab(null, new JSONArray()), tab(null, new JSONArray())), response(new JSONObject().put("tab_type", 29))}) {
            try { SearchProtocol.page(malformed); fail("Invalid response was accepted"); }
            catch (IOException expected) { assertEquals("搜索暂时不可用，请稍后重试", expected.getMessage()); }
        }
    }

    @Test public void restrictedSearchReturnsARecognizedFixedDiagnosticWithoutUpstreamText() throws Exception {
        for (String codeKey : new String[]{"code", "status_code"}) {
            JSONObject response = new JSONObject().put(codeKey, 101144).put("message", "fixture-upstream-sensitive");
            try { SearchProtocol.page(response); fail("Restricted search was accepted"); }
            catch (IOException expected) {
                assertEquals("搜索请求暂时受限（101144），请稍后重试", expected.getMessage());
                assertTrue(expected instanceof SearchProtocol.SearchException);
                assertEquals(101144, ((SearchProtocol.SearchException) expected).getCode());
                assertFalse(expected.getMessage().contains("fixture-upstream-sensitive"));
            }
        }
    }

    @Test public void paginationReadsDramaNativeCursorRatherThanTheOtherTab() throws Exception {
        JSONObject general = tab(11, new JSONArray()).put("has_more", false).put("next_offset", 999);
        JSONObject drama = tab(29, new JSONArray().put(series("12345678", "目标作品")))
                .put("has_more", true).put("next_offset", "12").put("passback", "native-passback").put("search_id", "native-search");
        SearchProtocol.Page page = SearchProtocol.page(response(general, drama));
        assertEquals(1, page.rawCount);
        assertEquals("12", page.nextOffset);
        assertEquals("native-passback", page.passback);
        assertEquals("native-search", page.searchId);
        assertTrue(page.hasMore);
    }

    @Test public void malformedRowsPreserveUsableRowsAndMarkThePageIncomplete() throws Exception {
        JSONArray rows = new JSONArray().put("wrong").put(new JSONObject().put("video_data", 17))
                .put(new JSONObject().put("video_data", new JSONArray().put(series("12345678", "保留作品")).put(9)));
        SearchProtocol.Page page = SearchProtocol.page(response(tab(29, rows)));
        assertFalse(page.complete);
        assertEquals(1, page.items.size());
        assertEquals("保留作品", page.items.get(0).title);
    }
}
