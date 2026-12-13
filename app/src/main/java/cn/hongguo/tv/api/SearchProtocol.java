package cn.hongguo.tv.api;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Shared drama-tab request and response contract for search and season discovery. */
public final class SearchProtocol {
    private SearchProtocol() { }

    /** Only recognized search failures receive a user-facing diagnostic. */
    public static final class SearchException extends IOException {
        private SearchException() {
            super("搜索请求暂时受限（101144），请稍后重试");
        }

        public int getCode() { return 101144; }
    }

    public static Map<String, String> query(String text, String offset, String passback, String searchId) {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("query", text == null ? "" : text.trim());
        query.put("tab_name", "feed");
        query.put("tab_type", "29");
        query.put("search_source", "1");
        query.put("offset", offset == null || offset.isEmpty() ? "0" : offset);
        query.put("count", "0");
        query.put("use_correct", "false");
        if (passback != null && !passback.isEmpty()) query.put("passback", passback);
        if (searchId != null && !searchId.isEmpty()) query.put("search_id", searchId);
        return query;
    }

    public static final class Page {
        public final List<Api.Series> items;
        public final String nextOffset, passback, searchId;
        public final boolean hasMore, complete;
        public final int rawCount;

        private Page(List<Api.Series> items, String nextOffset, String passback, String searchId,
                     boolean hasMore, boolean complete, int rawCount) {
            this.items = items;
            this.nextOffset = nextOffset;
            this.passback = passback;
            this.searchId = searchId;
            this.hasMore = hasMore;
            this.complete = complete;
            this.rawCount = rawCount;
        }
    }

    public static Page page(JSONObject response) throws IOException {
        if (response == null) throw unavailable();
        int code = response.optInt("code", response.optInt("status_code", 0));
        if (code == 101144) throw new SearchException();
        if (code != 0) throw unavailable();
        JSONArray tabs = response.optJSONArray("search_tabs");
        if (tabs == null) throw unavailable();
        if (tabs.length() == 0) return new Page(new ArrayList<>(), "", "", "", false, true, 0);
        JSONObject selected = null;
        for (int index = 0; index < tabs.length(); index++) {
            JSONObject tab = tabs.optJSONObject(index);
            if (tab != null && "29".equals(tab.optString("tab_type", ""))) {
                if (selected != null) throw unavailable();
                selected = tab;
            }
        }
        // Older responses can omit the type when they contain exactly one tab.
        // A typed non-drama tab, or an ambiguous multi-tab response, is never used.
        if (selected == null && tabs.length() == 1) {
            JSONObject only = tabs.optJSONObject(0);
            if (only != null && only.optString("tab_type", "").isEmpty()) selected = only;
        }
        JSONArray rows = selected == null ? null : selected.optJSONArray("data");
        if (rows == null) throw unavailable();
        List<Api.Series> items = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        boolean complete = response.optBoolean("_tv_search_complete", true);
        for (int index = 0; index < rows.length(); index++) {
            JSONObject cell = rows.optJSONObject(index);
            if (cell == null) { complete = false; continue; }
            Object videos = cell.opt("video_data");
            if (videos instanceof JSONArray) {
                JSONArray array = (JSONArray) videos;
                for (int video = 0; video < array.length(); video++) {
                    JSONObject value = array.optJSONObject(video);
                    if (value == null) complete = false;
                    else add(items, seen, value, cell);
                }
            } else if (videos instanceof JSONObject) {
                add(items, seen, (JSONObject) videos, cell);
            } else if (videos != null && videos != JSONObject.NULL) {
                complete = false;
            }
            add(items, seen, cell, cell);
        }
        return new Page(items, selected.optString("next_offset", ""),
                selected.optString("passback", ""), selected.optString("search_id", ""),
                selected.optBoolean("has_more", false), complete, rows.length());
    }

    private static void add(List<Api.Series> items, Set<String> seen, JSONObject video, JSONObject cell) {
        JSONObject detail = video.optJSONObject("video_detail");
        if (detail == null) detail = cell.optJSONObject("video_detail");
        int episodes = positive(video, "episode_cnt", "total_episode");
        if (episodes == 0) episodes = positive(detail, "episode_cnt", "total_episode");
        if (episodes == 0) episodes = positive(cell, "episode_cnt", "total_episode");
        if (first(video, "series_id").isEmpty() && first(detail, "series_id").isEmpty() && episodes == 0) return;
        String id = first(video, "series_id", "book_id");
        if (id.isEmpty()) id = first(detail, "series_id", "book_id");
        if (id.isEmpty()) id = first(cell, "series_id", "book_id", "search_result_id");
        String title = first(video, "title", "series_title");
        if (title.isEmpty()) title = first(detail, "series_title", "title");
        if (title.isEmpty()) title = first(cell, "title", "series_title");
        if (title.isEmpty()) {
            JSONObject highlight = cell.optJSONObject("search_high_light");
            title = first(highlight == null ? null : highlight.optJSONObject("title"), "text");
        }
        title = title.replaceAll("<[^>]+>", "").trim();
        if (!SeasonMatcher.validId(id) || title.isEmpty() || !seen.add(id)) return;
        Api.Series series = new Api.Series();
        series.seriesId = id;
        series.title = title.length() > 200 ? title.substring(0, 200) : title;
        series.episodeCount = episodes;
        series.cover = metadata(video, detail, cell, "cover", "series_cover");
        series.intro = metadata(video, detail, cell, "video_desc", "series_intro");
        series.hot = metadata(video, detail, cell, "rec_text");
        items.add(series);
    }

    private static String metadata(JSONObject video, JSONObject detail, JSONObject cell, String... keys) {
        String value = first(video, keys);
        if (value.isEmpty()) value = first(detail, keys);
        return value.isEmpty() ? first(cell, keys) : value;
    }

    private static String first(JSONObject object, String... keys) {
        if (object == null) return "";
        for (String key : keys) {
            if (object.isNull(key)) continue;
            Object value = object.opt(key);
            if (!(value instanceof String) && !(value instanceof Number)) continue;
            String text = String.valueOf(value).trim();
            if (!text.isEmpty()) return text;
        }
        return "";
    }

    private static int positive(JSONObject object, String... keys) {
        if (object != null) for (String key : keys) {
            int value = object.optInt(key, 0);
            if (value > 0) return value;
        }
        return 0;
    }

    static String cursorKey(String offset, String passback, String searchId) {
        return offset.length() + ":" + offset + passback.length() + ":" + passback
                + searchId.length() + ":" + searchId;
    }

    private static IOException unavailable() {
        return new IOException("搜索暂时不可用，请稍后重试");
    }
}
