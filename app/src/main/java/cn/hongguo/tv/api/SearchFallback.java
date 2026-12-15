package cn.hongguo.tv.api;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import cn.hongguo.tv.account.DeviceIdentity;

/** Search transport seam; account and HTTP state stay with their existing owners. */
public final class SearchFallback {
    public interface Mobile { JSONObject load(String query) throws IOException; }
    public interface Website {
        List<Api.Series> load(String query) throws IOException;
        default List<Api.Series> loadSuggestions(String query) throws IOException {
            return java.util.Collections.emptyList();
        }
    }
    public interface Details { Map<String, SeasonMatcher.Metadata> load(List<String> ids) throws IOException; }
    private SearchFallback() { }

    public static JSONObject search(String query, Mobile mobile, Website website, Details details) throws IOException {
        String text = validQuery(query);
        checkCanceled(null);
        IOException original;
        try {
            JSONObject response = mobile.load(text);
            checkCanceled(null);
            SearchProtocol.Page page = SearchProtocol.page(response);
            if (!page.complete && page.items.isEmpty()) throw new IOException("搜索响应暂时不可用");
            return response;
        } catch (DeviceIdentity.IdentityNotReadyException error) {
            throw error;
        } catch (IOException error) { checkCanceled(error); original = error; }
        try {
            checkCanceled(null);
            return verified(website.load(text), details, "official-web", 10, original);
        } catch (DeviceIdentity.IdentityNotReadyException error) {
            throw error;
        } catch (IOException unavailable) {
            checkCanceled(unavailable);
            // A complete result feed and autocomplete are independent website routes.
        } catch (JSONException unavailable) {
            checkCanceled(null);
        }
        try {
            checkCanceled(null);
            return verified(website.loadSuggestions(text), details, "official-web-suggestion", 8, original);
        } catch (DeviceIdentity.IdentityNotReadyException error) {
            throw error;
        } catch (IOException error) {
            checkCanceled(error);
            throw original;
        } catch (JSONException error) {
            checkCanceled(null);
            throw original;
        }
    }

    private static JSONObject verified(List<Api.Series> candidates, Details details, String source,
                                       int limit, IOException original) throws IOException, JSONException {
        checkCanceled(null);
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        if (candidates != null) for (Api.Series candidate : candidates) {
            if (candidate != null && SeasonMatcher.validId(candidate.seriesId)
                    && candidate.title != null && !candidate.title.trim().isEmpty()) unique.add(candidate.seriesId);
            if (unique.size() == limit) break;
        }
        if (unique.isEmpty()) throw original;
        List<String> ids = new ArrayList<>(unique);
        Map<String, SeasonMatcher.Metadata> metadata = details.load(ids);
        checkCanceled(null);
        JSONArray rows = new JSONArray();
        for (String id : ids) {
            SeasonMatcher.Metadata detail = metadata == null ? null : metadata.get(id);
            Api.Series series = detail == null ? null : detail.series;
            if (series == null || !id.equals(series.seriesId) || series.title == null
                    || series.title.trim().isEmpty() || series.episodeCount <= 0) continue;
            rows.put(new JSONObject().put("series_id", id).put("series_title", series.title)
                    .put("series_cover", series.cover).put("series_intro", series.intro)
                    .put("total_episode", series.episodeCount));
        }
        if (rows.length() == 0) throw original;
        JSONObject tab = new JSONObject().put("tab_type", 29).put("data", rows).put("has_more", false);
        return new JSONObject().put("code", 0).put("search_tabs", new JSONArray().put(tab))
                .put("_tv_search_source", source).put("_tv_search_limit", limit)
                .put("_tv_search_complete", false)
                .put("_tv_mobile_error_code", original instanceof SearchProtocol.SearchException
                        ? ((SearchProtocol.SearchException) original).getCode() : -1);
    }

    static void checkCanceled(IOException failure) throws InterruptedIOException {
        if (failure instanceof InterruptedIOException && !(failure instanceof java.net.SocketTimeoutException))
            throw (InterruptedIOException) failure;
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("搜索读取已取消");
    }

    static String validQuery(String query) throws IOException {
        String text = query == null ? "" : query.trim();
        if (text.isEmpty() || text.length() > 80) throw new IOException("请输入 1–80 个字的剧名");
        for (int index = 0; index < text.length(); index++)
            if (Character.isISOControl(text.charAt(index))) throw new IOException("搜索关键词格式不正确");
        return text;
    }
}
