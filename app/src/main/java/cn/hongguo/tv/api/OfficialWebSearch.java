package cn.hongguo.tv.api;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.GZIPInputStream;

/** Anonymous website result and suggestion candidates. No account headers or shared cookies. */
public final class OfficialWebSearch implements SearchFallback.Website, SeasonDiscovery.Website {
    private static final String ORIGIN = "https://hongguoduanju.com";
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    interface Connections { HttpURLConnection open(URL url) throws IOException; }
    private final Connections connections;

    public OfficialWebSearch() { this(url -> (HttpURLConnection) url.openConnection()); }
    OfficialWebSearch(Connections connections) { this.connections = connections; }

    public static List<Api.Series> search(String query) throws IOException {
        return new OfficialWebSearch().load(query);
    }

    @Override public List<Api.Series> load(String query) throws IOException {
        return load(query, "result", "searchList", 40);
    }

    @Override public List<Api.Series> loadSuggestions(String query) throws IOException {
        return load(query, "suggestion", "suggestionList", 8);
    }

    private List<Api.Series> load(String query, String route, String field, int limit) throws IOException {
        String text = SearchFallback.validQuery(query);
        URL url = new URL(ORIGIN + "/api/search/" + route + "?aid=8662&query="
                + URLEncoder.encode(text, StandardCharsets.UTF_8.name()));
        for (int attempt = 0; attempt < 2; attempt++) {
            SearchFallback.checkCanceled(null);
            List<Api.Series> result = request(url, field, limit);
            if (result != null) return result;
            // Only an HTTP 200 with no body is retried. The previous connection
            // has already been closed; valid empty JSON and HTTP errors stop.
        }
        throw unavailable();
    }

    private List<Api.Series> request(URL url, String field, int limit) throws IOException {
        HttpURLConnection connection = connections.open(url);
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(4000);
            connection.setReadTimeout(6000);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0");
            connection.setRequestProperty("Referer", ORIGIN + "/");
            // Leave compression negotiation/decompression to the platform.
            SearchFallback.checkCanceled(null);
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) throw unavailable();
            if (connection.getContentLengthLong() > MAX_BYTES) throw unavailable();
            try (BufferedInputStream raw = new BufferedInputStream(connection.getInputStream())) {
                raw.mark(1);
                int first = raw.read();
                SearchFallback.checkCanceled(null);
                if (first == -1) return null;
                raw.reset();
                try (InputStream in = "gzip".equalsIgnoreCase(connection.getContentEncoding()) ? new GZIPInputStream(raw) : raw;
                     ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                    byte[] buffer = new byte[8192];
                    int count;
                    while ((count = in.read(buffer)) != -1) {
                        SearchFallback.checkCanceled(null);
                        if (bytes.size() + count > MAX_BYTES) throw unavailable();
                        bytes.write(buffer, 0, count);
                    }
                    SearchFallback.checkCanceled(null);
                    if (bytes.size() == 0) return null;
                    return parse(new JSONObject(bytes.toString(StandardCharsets.UTF_8.name())), field, limit);
                }
            }
        } catch (IOException error) {
            SearchFallback.checkCanceled(error);
            // Neither server bodies nor request URLs enter UI/log diagnostics.
            throw unavailable();
        } catch (JSONException error) {
            throw unavailable();
        } finally {
            connection.disconnect();
        }
    }

    static List<Api.Series> parse(JSONObject response) throws IOException {
        return parse(response, "searchList", 40);
    }

    private static List<Api.Series> parse(JSONObject response, String field, int limit) throws IOException {
        if (response == null || response.optInt("code", 0) != 0) throw unavailable();
        JSONArray rows = response.optJSONArray(field);
        if (rows == null) throw unavailable();
        List<Api.Series> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int index = 0; index < rows.length() && index < 100 && result.size() < limit; index++) {
            JSONObject cell = rows.optJSONObject(index);
            Object videos = cell == null ? null : cell.opt("video_data");
            if (videos instanceof JSONObject) add(result, seen, (JSONObject) videos);
            else if (videos instanceof JSONArray) {
                JSONArray array = (JSONArray) videos;
                for (int video = 0; video < array.length() && video < 100 && result.size() < limit; video++)
                    add(result, seen, array.optJSONObject(video));
            }
        }
        return result;
    }

    private static void add(List<Api.Series> rows, Set<String> seen, JSONObject video) {
        if (video == null) return;
        String id = video.optString("series_id", "");
        String title = video.optString("series_title", "").trim();
        if (!SeasonMatcher.validId(id) || title.isEmpty() || !seen.add(id)) return;
        Api.Series item = new Api.Series();
        item.seriesId = id;
        item.title = title.length() > 200 ? title.substring(0, 200) : title;
        String cover = video.optString("series_cover", "");
        item.cover = cover.startsWith("https://") && cover.length() <= 2048 ? cover : "";
        // The website count is not official episode metadata; verify it separately.
        rows.add(item);
    }

    private static IOException unavailable() { return new IOException("官网搜索暂时不可用"); }
}
