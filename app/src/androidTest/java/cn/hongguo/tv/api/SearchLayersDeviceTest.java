package cn.hongguo.tv.api;

import android.content.Context;
import android.os.Bundle;
import android.test.InstrumentationTestCase;
import cn.hongguo.tv.account.Account;
import cn.hongguo.tv.sign.RequestSigner;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import org.json.JSONArray;
import org.json.JSONObject;

/** One production fallback attempt; records fixed stages, codes and shape counts only. */
public final class SearchLayersDeviceTest extends InstrumentationTestCase {
    private final List<Bundle> reports = new ArrayList<>();

    private Bundle stage(String name) {
        Bundle bundle = new Bundle(); bundle.putString("searchLayer", name); reports.add(bundle); return bundle;
    }

    private static Object call(Api api, String name, Class<?>[] types, Object... args) throws IOException {
        try {
            Method method = Api.class.getDeclaredMethod(name, types); method.setAccessible(true);
            return method.invoke(api, args);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            if (cause instanceof IOException) throw (IOException) cause;
            throw new IOException("Layer fixture invocation failed");
        } catch (ReflectiveOperationException error) { throw new IOException("Layer fixture method missing"); }
    }

    public void testSingleProductionFallbackAndMetadataShape() throws Exception {
        Context context = getInstrumentation().getTargetContext();
        assertEquals("cn.hongguo.tv.qa", context.getPackageName());
        Account account = Account.load(context);
        assertTrue("Anonymous QA required", account.cookie.isEmpty() && account.token.isEmpty());
        String query = ((android.test.InstrumentationTestRunner) getInstrumentation()).getArguments().getString("searchQuery", "重生");
        Api api = new Api(context);
        OfficialWebSearch website = new OfficialWebSearch(url -> new ObservedConnection(url, stage(
                url.getPath().endsWith("suggestion") ? "suggestion-http" : "full-http")));
        SearchFallback.Website observedWebsite = new SearchFallback.Website() {
            @Override public List<Api.Series> load(String text) throws IOException { return read(false, text); }
            @Override public List<Api.Series> loadSuggestions(String text) throws IOException { return read(true, text); }
            private List<Api.Series> read(boolean suggestions, String text) throws IOException {
                Bundle report = stage(suggestions ? "suggestion-parse" : "full-parse");
                try {
                    List<Api.Series> rows = suggestions ? website.loadSuggestions(text) : website.load(text);
                    report.putInt("parsedCandidates", rows.size()); return rows;
                } catch (IOException error) { report.putBoolean("readFailed", true); throw error; }
            }
        };
        JSONObject result = null;
        IOException failed = null;
        try {
            result = SearchFallback.search(query, text -> {
                Bundle report = stage("mobile");
                try {
                    JSONObject raw = (JSONObject) call(api, "get", new Class<?>[]{String.class, Map.class},
                            "/reading/bookapi/search/tab/v", SearchProtocol.query(text, "0", "", ""));
                    report.putInt("businessCode", raw.optInt("code", -1));
                    report.putBoolean("signerReady", RequestSigner.isReady()); return raw;
                } catch (IOException error) { report.putBoolean("readFailed", true); throw error; }
            }, observedWebsite, ids -> {
                Bundle report = stage("metadata"); report.putInt("requestedIds", ids.size());
                try {
                    String body = (String) call(api, "episodesBody", new Class<?>[]{String.class}, android.text.TextUtils.join(",", ids));
                    JSONObject raw = (JSONObject) call(api, "post", new Class<?>[]{String.class, String.class},
                            "/novel/player/multi_video_detail/v1/", body);
                    report.putInt("businessCode", raw.optInt("code", -1));
                    JSONObject data = raw.optJSONObject("data");
                    int keyed = 0, titled = 0, declaredMismatch = 0, knownTotal = 0, episodeRows = 0;
                    for (String id : ids) {
                        JSONObject entry = data == null ? null : data.optJSONObject(id);
                        JSONObject video = entry == null ? null : entry.optJSONObject("video_data");
                        if (video == null) continue;
                        keyed++;
                        if (!video.optString("series_title", video.optString("title", "")).trim().isEmpty()) titled++;
                        String declared = video.optString("series_id", video.optString("book_id", ""));
                        if (!declared.isEmpty() && !id.equals(declared)) declaredMismatch++;
                        if (video.optInt("total_episode", 0) > 0) knownTotal++;
                        JSONArray episodes = video.optJSONArray("video_list");
                        if (episodes != null && episodes.length() > 0) episodeRows++;
                    }
                    report.putInt("keyedVideoEntries", keyed); report.putInt("titledEntries", titled);
                    report.putInt("declaredIdentityMismatches", declaredMismatch); report.putInt("positiveTotalEntries", knownTotal);
                    report.putInt("entriesWithEpisodeRows", episodeRows);
                    Map<String, SeasonMatcher.Metadata> accepted = Api.verifiedSearchDetails(ids, raw);
                    int counts = 0;
                    for (String id : ids) {
                        SeasonMatcher.Metadata detail = accepted.get(id);
                        if (detail != null && detail.series.episodeCount > 0) counts++;
                    }
                    report.putInt("acceptedIdentities", accepted.size()); report.putInt("acceptedWithCount", counts);
                    return accepted;
                } catch (IOException error) { report.putBoolean("readFailed", true); throw error; }
            });
        } catch (IOException error) { failed = error; }
        Bundle finalState = stage("final"); finalState.putBoolean("signerReady", RequestSigner.isReady());
        finalState.putBoolean("success", result != null);
        if (result != null) {
            finalState.putString("source", result.optString("_tv_search_source", "mobile"));
            finalState.putInt("displayedResults", SearchProtocol.page(result).items.size());
        } else if (failed instanceof SearchProtocol.SearchException) {
            finalState.putInt("originalBusinessCode", ((SearchProtocol.SearchException) failed).getCode());
        }
        for (Bundle report : reports) getInstrumentation().sendStatus(2, report);
        assertNotNull("Production fallback did not return verified candidates; see layer counts", result);
        assertTrue("Search result is empty", SearchProtocol.page(result).items.size() > 0);
    }

    private static final class ObservedConnection extends HttpURLConnection {
        private final HttpURLConnection actual;
        private final Bundle report;
        ObservedConnection(URL url, Bundle report) throws IOException {
            super(url); actual = (HttpURLConnection) url.openConnection(); this.report = report;
        }
        @Override public void setInstanceFollowRedirects(boolean value) { actual.setInstanceFollowRedirects(value); }
        @Override public void setUseCaches(boolean value) { actual.setUseCaches(value); }
        @Override public void setConnectTimeout(int value) { actual.setConnectTimeout(value); }
        @Override public void setReadTimeout(int value) { actual.setReadTimeout(value); }
        @Override public void setRequestProperty(String name, String value) { actual.setRequestProperty(name, value); }
        @Override public int getResponseCode() throws IOException {
            int code = actual.getResponseCode(); report.putInt("httpStatus", code); return code;
        }
        @Override public long getContentLengthLong() { return actual.getContentLengthLong(); }
        @Override public String getContentEncoding() {
            String encoding = actual.getContentEncoding();
            report.putString("encoding", encoding == null ? "absent-or-transparent" : "gzip".equalsIgnoreCase(encoding) ? "gzip" : "other");
            return encoding;
        }
        @Override public InputStream getInputStream() throws IOException {
            return new FilterInputStream(actual.getInputStream()) {
                final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                @Override public int read() throws IOException {
                    int value = super.read(); if (value >= 0 && bytes.size() < 2 * 1024 * 1024) bytes.write(value); return value;
                }
                @Override public int read(byte[] buffer, int off, int len) throws IOException {
                    int count = in.read(buffer, off, len);
                    if (count > 0 && bytes.size() + count <= 2 * 1024 * 1024) bytes.write(buffer, off, count);
                    return count;
                }
                @Override public void close() throws IOException {
                    report.putInt("streamBytes", bytes.size());
                    try {
                        byte[] raw = bytes.toByteArray();
                        if ("gzip".equalsIgnoreCase(actual.getContentEncoding())) {
                            try (InputStream decoded = new GZIPInputStream(new ByteArrayInputStream(raw)); ByteArrayOutputStream text = new ByteArrayOutputStream()) {
                                byte[] block = new byte[8192]; int n;
                                while ((n = decoded.read(block)) >= 0) { if (text.size() + n > 2 * 1024 * 1024) throw new IOException("Bounded"); text.write(block, 0, n); }
                                raw = text.toByteArray();
                            }
                        }
                        report.putInt("decodedBytes", raw.length);
                        JSONObject body = new JSONObject(new String(raw, "UTF-8"));
                        JSONArray rows = body.optJSONArray(url.getPath().endsWith("suggestion") ? "suggestionList" : "searchList");
                        report.putInt("rawRows", rows == null ? -1 : rows.length());
                    } catch (Exception malformed) { report.putBoolean("shapeFailed", true); }
                    finally { super.close(); }
                }
            };
        }
        @Override public void disconnect() { actual.disconnect(); }
        @Override public boolean usingProxy() { return actual.usingProxy(); }
        @Override public void connect() throws IOException { actual.connect(); }
    }
}
