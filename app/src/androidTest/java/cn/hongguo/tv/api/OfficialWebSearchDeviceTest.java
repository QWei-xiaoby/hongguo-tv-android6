package cn.hongguo.tv.api;

import android.content.Context;
import android.os.Bundle;
import android.test.InstrumentationTestCase;
import cn.hongguo.tv.account.Account;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;

/** One anonymous result request, public response shape only; no response bodies or URLs logged. */
public final class OfficialWebSearchDeviceTest extends InstrumentationTestCase {
    public void testWebsiteResultAndVerifiedDetails() throws Exception {
        Context context = getInstrumentation().getTargetContext();
        assertEquals("cn.hongguo.tv.qa", context.getPackageName());
        Account account = Account.load(context);
        assertTrue("Live search diagnostic requires an empty QA session", account.cookie.isEmpty() && account.token.isEmpty());
        Bundle args = ((android.test.InstrumentationTestRunner) getInstrumentation()).getArguments();
        String query = args.getString("searchQuery", "重生");
        boolean suggestion = "suggestion".equals(args.getString("websiteRoute"));
        URL url = new URL("https://hongguoduanju.com/api/search/" + (suggestion ? "suggestion" : "result") + "?aid=8662&query="
                + URLEncoder.encode(query, "UTF-8"));
        boolean direct = "direct".equals(args.getString("websiteTransport"));
        boolean automaticEncoding = "auto".equals(args.getString("acceptEncoding"));
        HttpURLConnection connection = (HttpURLConnection) (direct ? url.openConnection(java.net.Proxy.NO_PROXY) : url.openConnection());
        connection.setConnectTimeout(4000); connection.setReadTimeout(6000);
        connection.setInstanceFollowRedirects(false); connection.setUseCaches(false);
        connection.setRequestProperty("User-Agent", "Mozilla/5.0");
        connection.setRequestProperty("Referer", "https://hongguoduanju.com/");
        if (!automaticEncoding) connection.setRequestProperty("Accept-Encoding", "identity");
        Bundle report = new Bundle();
        report.putString("searchProbe", suggestion ? "official-website-suggestion" : "official-website-result");
        report.putBoolean("requestDirect", direct);
        report.putBoolean("automaticEncoding", automaticEncoding);
        java.net.ProxySelector selector = java.net.ProxySelector.getDefault();
        List<java.net.Proxy> proxies = selector == null ? java.util.Collections.emptyList() : selector.select(url.toURI());
        boolean httpProxy = false;
        for (java.net.Proxy proxy : proxies) if (proxy.type() == java.net.Proxy.Type.HTTP) httpProxy = true;
        report.putBoolean("defaultHttpProxySelected", httpProxy);
        try {
            int code = connection.getResponseCode();
            report.putInt("websiteHttpStatus", code);
            InputStream stream = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            if (stream != null) try (InputStream input = stream) {
                byte[] buffer = new byte[8192]; int count;
                while ((count = input.read(buffer)) != -1) {
                    if (bytes.size() + count > 2 * 1024 * 1024) throw new java.io.IOException("Bounded response exceeded");
                    bytes.write(buffer, 0, count);
                }
            }
            report.putInt("websiteBodyBytes", bytes.size());
            if (code != 200) {
                getInstrumentation().sendStatus(2, report);
                fail("Official website search returned HTTP " + code);
            }
            List<Api.Series> candidates;
            try {
                JSONObject body = new JSONObject(bytes.toString("UTF-8"));
                if (suggestion) {
                    // Diagnostic uses the same candidate shape as result, without changing the production route.
                    body = new JSONObject().put("code", body.optInt("code", 0))
                            .put("searchList", body.getJSONArray("suggestionList"));
                }
                candidates = OfficialWebSearch.parse(body);
            } catch (Exception error) {
                report.putString("websiteParseFailure", error.getClass().getSimpleName());
                getInstrumentation().sendStatus(2, report);
                throw new AssertionError("Official website search did not return usable JSON series");
            }
            report.putInt("websiteCandidateCount", candidates.size());
            List<String> ids = new ArrayList<>();
            for (Api.Series candidate : candidates) { ids.add(candidate.seriesId); if (ids.size() == (suggestion ? 8 : 10)) break; }
            if (!ids.isEmpty()) {
                Map<String, SeasonMatcher.Metadata> details = new Api(context).seasonDetails(ids);
                int verified = 0;
                for (String id : ids) {
                    SeasonMatcher.Metadata metadata = details.get(id);
                    if (metadata != null && id.equals(metadata.series.seriesId) && metadata.series.episodeCount > 0) verified++;
                }
                report.putInt("verifiedDetailCount", verified);
                report.putBoolean("signerReady", cn.hongguo.tv.sign.RequestSigner.isReady());
                assertTrue("Native signer did not initialize for official details", cn.hongguo.tv.sign.RequestSigner.isReady());
            }
            getInstrumentation().sendStatus(2, report);
            assertFalse("Official website search returned no series", candidates.isEmpty());
            assertTrue("No website result passed official detail verification", report.getInt("verifiedDetailCount") > 0);
        } finally { connection.disconnect(); }
    }
}
