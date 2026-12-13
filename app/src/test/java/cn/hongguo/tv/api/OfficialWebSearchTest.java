package cn.hongguo.tv.api;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.InputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.util.List;
import java.util.zip.GZIPOutputStream;
import static org.junit.Assert.*;

public class OfficialWebSearchTest {
    private static final class Response extends HttpURLConnection {
        final byte[] bytes;
        final String encoding;
        boolean closed;
        int status = 200;
        IOException inputFailure;
        Response(URL url, String body) { this(url, body.getBytes(java.nio.charset.StandardCharsets.UTF_8), null); }
        Response(URL url, byte[] body, String encoding) { super(url); bytes = body; this.encoding = encoding; }
        @Override public int getResponseCode() { return status; }
        @Override public long getContentLengthLong() { return bytes.length; }
        @Override public String getContentEncoding() { return encoding; }
        @Override public InputStream getInputStream() throws IOException {
            if (inputFailure != null) throw inputFailure;
            return new ByteArrayInputStream(bytes);
        }
        @Override public void disconnect() { closed = true; }
        @Override public boolean usingProxy() { return false; }
        @Override public void connect() { }
    }
    private static JSONObject video(String id, String title) throws Exception {
        return new JSONObject().put("series_id", id).put("series_title", title)
                .put("episode_cnt", 999).put("series_cover", "https://fixture.invalid/cover.png");
    }

    private static byte[] gzip(String text) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (GZIPOutputStream out = new GZIPOutputStream(bytes)) {
            out.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        return bytes.toByteArray();
    }

    @Test public void fullRequestUsesOfficialParametersAndLeavesCompressionToThePlatform() throws Exception {
        String body = new JSONObject().put("searchList", new JSONArray().put(new JSONObject()
                .put("video_data", video("12345678", "你好作品")))).toString();
        final Response[] connection = new Response[1];
        OfficialWebSearch website = new OfficialWebSearch(url -> {
            assertEquals("https", url.getProtocol()); assertEquals("hongguoduanju.com", url.getHost());
            assertEquals("/api/search/result", url.getPath());
            assertEquals("aid=8662&query=你好 & 测试", URLDecoder.decode(url.getQuery(), "UTF-8"));
            return connection[0] = new Response(url, body);
        });
        List<Api.Series> result = website.load(" 你好 & 测试 ");
        assertEquals(1, result.size());
        Response response = connection[0];
        assertNull("Identity encoding returned an empty response on the actual TV path", response.getRequestProperty("Accept-Encoding"));
        assertEquals("Mozilla/5.0", response.getRequestProperty("User-Agent"));
        assertEquals("https://hongguoduanju.com/", response.getRequestProperty("Referer"));
        assertNull(response.getRequestProperty("Cookie")); assertNull(response.getRequestProperty("x-tt-token"));
        assertFalse(response.getInstanceFollowRedirects()); assertFalse(response.getUseCaches());
        assertTrue(response.closed);
    }

    @Test public void fullResultsAcceptObjectAndArrayVideoDataAndDeduplicateIdentity() throws Exception {
        JSONObject first = video("12345678", "官网作品");
        JSONObject response = new JSONObject().put("searchList", new JSONArray()
                .put(new JSONObject().put("video_data", first))
                .put(new JSONObject().put("video_data", new JSONArray().put(first).put(video("23456789", "第二部"))))
                .put(new JSONObject().put("word", "只有文字的建议"))
                .put(new JSONObject().put("video_data", video("invalid", "错误身份")))
                .put(new JSONObject().put("video_data", video("34567890", " "))));
        List<Api.Series> rows = OfficialWebSearch.parse(response);
        assertEquals(2, rows.size()); assertEquals("12345678", rows.get(0).seriesId);
        assertEquals("第二部", rows.get(1).title); assertEquals(0, rows.get(0).episodeCount);
        assertEquals("https://fixture.invalid/cover.png", rows.get(0).cover);
    }

    @Test public void suggestionRequestDecodesGzipAndOnlyReturnsEightIdentifiedSeries() throws Exception {
        JSONArray rows = new JSONArray().put(new JSONObject().put("word", "只有文字"))
                .put(new JSONObject().put("video_data", video("invalid", "错误身份")))
                .put(new JSONObject().put("video_data", video("12345678", "你好作品")))
                .put(new JSONObject().put("video_data", video("12345678", "重复身份")));
        for (int index = 1; index < 12; index++) rows.put(new JSONObject().put("video_data",
                new JSONArray().put(video(String.valueOf(12345678 + index), "你好作品" + index))));
        byte[] compressed = gzip(new JSONObject().put("suggestionList", rows).toString());
        Response[] response = new Response[1];
        OfficialWebSearch website = new OfficialWebSearch(url -> {
            assertEquals("/api/search/suggestion", url.getPath());
            assertEquals("aid=8662&query=你好", URLDecoder.decode(url.getQuery(), "UTF-8"));
            return response[0] = new Response(url, compressed, "gzip");
        });
        List<Api.Series> result = website.loadSuggestions("你好");
        assertEquals(8, result.size());
        assertEquals("12345678", result.get(0).seriesId);
        assertEquals("12345685", result.get(7).seriesId);
        for (Api.Series series : result) assertEquals(0, series.episodeCount);
        assertNull(response[0].getRequestProperty("Accept-Encoding"));
        assertNull(response[0].getRequestProperty("Cookie"));
        assertNull(response[0].getRequestProperty("x-tt-token"));
        assertEquals("GET", response[0].getRequestMethod());
        assertTrue(response[0].closed);
    }

    @Test public void gzipResponseLimitAppliesAfterDecompressionAndDisconnects() throws Exception {
        String validJson = new JSONObject().put("suggestionList", new JSONArray().put(new JSONObject()
                .put("video_data", video("12345678", "有效作品")))).toString();
        char[] padding = new char[2 * 1024 * 1024 + 1];
        java.util.Arrays.fill(padding, ' ');
        byte[] compressed = gzip(new String(padding) + validJson);
        assertTrue("Fixture must pass the compressed content-length limit", compressed.length < 8192);
        Response[] response = new Response[1];
        OfficialWebSearch website = new OfficialWebSearch(url -> response[0] = new Response(url, compressed, "gzip"));
        try { website.loadSuggestions("你好"); fail("Oversized decoded result was accepted"); }
        catch (IOException expected) { assertEquals("官网搜索暂时不可用", expected.getMessage()); }
        assertTrue(response[0].closed);
    }

    @Test public void unavailableSuggestionBodiesNeverBecomePlayableCandidates() throws Exception {
        String[] bodies = {"", "<html>fixture</html>", "{}", "{\"suggestionList\":\"wrong\"}",
                "{\"code\":7,\"suggestionList\":[]}"};
        for (String body : bodies) {
            Response[] response = new Response[1];
            OfficialWebSearch website = new OfficialWebSearch(url -> response[0] = new Response(url, body));
            try { website.loadSuggestions("你好"); fail("Unavailable suggestion response was accepted"); }
            catch (IOException expected) { assertEquals("官网搜索暂时不可用", expected.getMessage()); }
            assertTrue(response[0].closed);
        }
        String textOnly = new JSONObject().put("suggestionList", new JSONArray()
                .put(new JSONObject().put("word", "文本建议"))
                .put(new JSONObject().put("video_data", video("invalid", "错误身份")))) .toString();
        assertTrue(new OfficialWebSearch(url -> new Response(url, textOnly)).loadSuggestions("你好").isEmpty());
    }

    @Test public void emptyHttp200RetriesOnceAfterDisconnectingAndThenReturnsVerifiedShape() throws Exception {
        String body = new JSONObject().put("suggestionList", new JSONArray().put(new JSONObject()
                .put("video_data", video("12345678", "爱情作品")))).toString();
        java.util.List<Response> responses = new java.util.ArrayList<>();
        java.util.List<URL> urls = new java.util.ArrayList<>();
        OfficialWebSearch website = new OfficialWebSearch(url -> {
            if (!responses.isEmpty()) assertTrue("The empty connection must be released before retry", responses.get(0).closed);
            urls.add(url);
            Response response = new Response(url, responses.isEmpty() ? "" : body);
            responses.add(response);
            return response;
        });
        List<Api.Series> result = website.loadSuggestions("爱情");
        assertEquals(1, result.size()); assertEquals("12345678", result.get(0).seriesId);
        assertEquals(2, responses.size()); assertEquals(urls.get(0), urls.get(1));
        assertTrue(responses.get(1).closed);
        for (Response response : responses) assertNull(response.getRequestProperty("Accept-Encoding"));
    }

    @Test public void twoEmptyHttp200ResponsesThrowAndStopAtTwoReleasedConnections() throws Exception {
        java.util.List<Response> responses = new java.util.ArrayList<>();
        OfficialWebSearch website = new OfficialWebSearch(url -> {
            if (!responses.isEmpty()) assertTrue(responses.get(responses.size() - 1).closed);
            assertTrue("Empty response retry exceeded the two-request budget", responses.size() < 2);
            Response response = new Response(url, "");
            responses.add(response);
            return response;
        });
        IOException error = assertThrows(IOException.class, () -> website.loadSuggestions("爱情"));
        assertEquals("官网搜索暂时不可用", error.getMessage());
        assertEquals(2, responses.size());
        for (Response response : responses) assertTrue(response.closed);
    }

    @Test public void validEmptyAndNonemptyInvalidOrDeniedResponsesNeverRetry() throws Exception {
        String[] bodies = {"{\"suggestionList\":[]}", "{\"suggestionList\":[{\"word\":\"文本\"}]}",
                "<html>fixture</html>", "{\"code\":7,\"suggestionList\":[]}"};
        for (int variant = 0; variant < bodies.length + 2; variant++) {
            final int mode = variant;
            java.util.List<Response> responses = new java.util.ArrayList<>();
            OfficialWebSearch website = new OfficialWebSearch(url -> {
                assertTrue("Only empty HTTP 200 may retry", responses.isEmpty());
                Response response = new Response(url, mode < bodies.length ? bodies[mode] : "");
                if (mode >= bodies.length) response.status = mode == bodies.length ? 403 : 444;
                responses.add(response);
                return response;
            });
            if (mode < 2) assertTrue(website.loadSuggestions("爱情").isEmpty());
            else assertThrows(IOException.class, () -> website.loadSuggestions("爱情"));
            assertEquals(1, responses.size());
            assertTrue(responses.get(0).closed);
        }
    }

    @Test public void interruptedReadPropagatesTheActualExceptionWithoutRetrying() throws Exception {
        InterruptedIOException interrupted = new InterruptedIOException("fixture interrupted read");
        java.util.List<Response> responses = new java.util.ArrayList<>();
        OfficialWebSearch website = new OfficialWebSearch(url -> {
            assertTrue("Interrupted requests must not be retried", responses.isEmpty());
            Response response = new Response(url, "");
            response.inputFailure = interrupted;
            responses.add(response);
            return response;
        });
        assertSame(interrupted, assertThrows(InterruptedIOException.class, () -> website.loadSuggestions("爱情")));
        assertEquals(1, responses.size());
        assertTrue(responses.get(0).closed);
    }

    @Test public void preexistingInterruptDoesNotOpenAConnectionOrClearTheFlag() throws Exception {
        OfficialWebSearch website = new OfficialWebSearch(url -> {
            fail("Interrupted worker opened a website connection"); return null;
        });
        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedIOException.class, () -> website.loadSuggestions("爱情"));
            assertTrue("Interrupt status was cleared", Thread.currentThread().isInterrupted());
        } finally { Thread.interrupted(); }
    }

    @Test public void textSuggestionsMissingFullResultsAndBusinessErrorsAreNotSearchSuccess() throws Exception {
        for (JSONObject response : new JSONObject[]{null, new JSONObject(),
                new JSONObject().put("suggestionList", new JSONArray()),
                new JSONObject().put("code", 7).put("searchList", new JSONArray()),
                new JSONObject().put("searchList", "wrong")}) {
            try { OfficialWebSearch.parse(response); fail("Malformed website response accepted"); }
            catch (IOException expected) { assertFalse(expected.getMessage().contains("wrong")); }
        }
        assertTrue(OfficialWebSearch.parse(new JSONObject().put("searchList", new JSONArray())).isEmpty());
    }

    @Test public void websiteCandidateCountAndMetadataAreBounded() throws Exception {
        JSONArray rows = new JSONArray();
        for (int index = 0; index < 120; index++) rows.put(new JSONObject().put("video_data",
                video(String.valueOf(12345678 + index), String.join("", java.util.Collections.nCopies(250, "字")))));
        List<Api.Series> parsed = OfficialWebSearch.parse(new JSONObject().put("code", 0).put("searchList", rows));
        assertEquals(40, parsed.size()); assertEquals(200, parsed.get(0).title.length());
    }
}
