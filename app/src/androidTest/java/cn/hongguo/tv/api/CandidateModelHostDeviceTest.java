package cn.hongguo.tv.api;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.test.InstrumentationTestCase;
import cn.hongguo.tv.account.Account;
import cn.hongguo.tv.account.ContentBody;
import cn.hongguo.tv.account.DeviceIdentity;
import cn.hongguo.tv.account.DeviceIdentityMigration;
import cn.hongguo.tv.net.Http;
import cn.hongguo.tv.sign.RequestSigner;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Host-only A/B with the same durable candidate and actual native signature. */
public final class CandidateModelHostDeviceTest extends InstrumentationTestCase {
    private static final String SERIES = "7663491547907755033";
    private static final String PROVEN_HOST = "api5-normal-sinfonlineb.fqnovel.com";

    @SuppressWarnings("unchecked")
    public void testSameCandidateModelRequestsCompareCurrentAndProvenHosts() throws Exception {
        Context context = getInstrumentation().getTargetContext();
        assertTrue("Only the isolated live QA installation is allowed",
                context.getPackageName().matches("cn\\.hongguo\\.tv\\.qa\\.livearm(32|64)\\.qa"));
        Account account = Account.load(context);
        assertTrue("No session may be used", !account.loggedIn()
                && account.cookie.isEmpty() && account.token.isEmpty());
        try { DeviceIdentity.awaitSnapshot(context); } catch (IOException ignored) { }
        DeviceIdentityMigration.FileStorage storage = new DeviceIdentityMigration.FileStorage(
                new File(context.getNoBackupFilesDir(), "installation-identity-v1.json"));
        DeviceIdentityMigration.Snapshot before;
        try (DeviceIdentityMigration.Lease ignored = storage.lock()) { before = storage.load(); }
        assertNotNull("The original installation state must exist", before);
        assertEquals("A diagnostic cannot consume another registration attempt", 1, before.registrationAttempts());
        DeviceIdentityMigration.Identity candidate = before.phase() == DeviceIdentityMigration.Phase.COMMITTED
                ? before.active() : before.candidate();
        assertNotNull("A diagnostic cannot create a candidate", candidate);
        String[] tuple = {candidate.deviceId(), candidate.installId(), candidate.cdid()};
        Api api = new Api(context, candidate);
        JSONArray episodes = Api.parseEpisodes(api.episodes(SERIES), SERIES);
        assertTrue("The same candidate must read the control episode detail", episodes.length() > 0);
        String item = episodes.getJSONObject(0).getString("vid");
        Method urlMethod = Api.class.getDeclaredMethod("url", String.class, Map.class);
        Method headersMethod = Api.class.getDeclaredMethod("headers", boolean.class);
        urlMethod.setAccessible(true); headersMethod.setAccessible(true);
        RequestSigner signer = new RequestSigner(context);
        Http.Signer adapter = (url, headers, bytes) -> headers.putAll(signer.sign(url, headers, bytes, tuple));

        Map<String, String> extra = new LinkedHashMap<>();
        extra.put("video_id", item); extra.put("need_all_video_definition", "1");
        String getUrl = (String) urlMethod.invoke(api, "/reading/bookapi/video_tab/video_model/v1/", extra);
        Map<String, String> getHeaders = (Map<String, String>) headersMethod.invoke(api, false);
        String postUrl = (String) urlMethod.invoke(api, "/novel/player/multi_video_model/v1/", null);
        Map<String, String> postHeaders = (Map<String, String>) headersMethod.invoke(api, true);
        ContentBody body = new ContentBody(modelBody(item));
        postHeaders.put("content-encoding", "gzip"); postHeaders.put("x-ss-stub", body.digest);
        boolean provenAccepted = false;
        for (boolean proven : new boolean[]{false, true}) {
            String label = proven ? "proven-host" : "current-host";
            String currentGet = proven ? Uri.parse(getUrl).buildUpon().authority(PROVEN_HOST).build().toString() : getUrl;
            String currentPost = proven ? Uri.parse(postUrl).buildUpon().authority(PROVEN_HOST).build().toString() : postUrl;
            boolean getAccepted = observe(label + "-model-get", item, Http.get(currentGet, getHeaders, adapter));
            boolean postAccepted = observe(label + "-model-post", item, Http.post(currentPost, postHeaders, body.bytes, adapter));
            if (proven) provenAccepted = getAccepted || postAccepted;
        }
        String completeUa = "com.phoenix.read/74732 (Linux; U; Android " + Build.VERSION.RELEASE
                + "; zh_CN; " + Build.MODEL + "; Build/" + Build.ID + ";tt-ok/3.12.13.20)";
        for (boolean manifest : new boolean[]{false, true}) {
            for (boolean completeAgent : new boolean[]{false, true}) {
                for (boolean proven : new boolean[]{false, true}) {
                    String label = (proven ? "proven" : "current") + (manifest ? "-manifest" : "-no-manifest")
                            + (completeAgent ? "-complete-agent" : "-compact-agent");
                    Uri.Builder builder = Uri.parse(getUrl).buildUpon();
                    if (proven) builder.authority(PROVEN_HOST);
                    if (manifest) builder.appendQueryParameter("manifest_version_code", "74732");
                    Map<String, String> variantHeaders = new LinkedHashMap<>(getHeaders);
                    variantHeaders.put("user-agent", completeAgent ? completeUa : "com.phoenix.read/74732");
                    boolean accepted = observe(label, item, Http.get(builder.build().toString(), variantHeaders, adapter));
                    provenAccepted |= accepted;
                }
            }
        }
        DeviceIdentityMigration.Snapshot after;
        try (DeviceIdentityMigration.Lease ignored = storage.lock()) { after = storage.load(); }
        assertNotNull(after);
        assertEquals(before.registrationAttempts(), after.registrationAttempts());
        assertEquals(before.phase(), after.phase());
        DeviceIdentityMigration.Identity preserved = after.phase() == DeviceIdentityMigration.Phase.COMMITTED
                ? after.active() : after.candidate();
        assertTrue("Host-only reads must preserve every candidate field", preserved != null
                && candidate.deviceId().equals(preserved.deviceId())
                && candidate.installId().equals(preserved.installId())
                && candidate.cdid().equals(preserved.cdid()));
        assertTrue("The PC-proven host must accept a model with the unchanged candidate", provenAccepted);
    }

    private boolean observe(String label, String item, Http.Response response) throws Exception {
        JSONObject parsed = null;
        if (response.body != null && !response.body.isEmpty()) {
            try { parsed = new JSONObject(response.body); } catch (org.json.JSONException ignored) { }
        }
        JSONObject model = parsed == null ? null : Api.findVideoModel(parsed, item);
        int count = parsed == null ? 0 : Api.trackCount(parsed);
        Bundle evidence = new Bundle();
        evidence.putString("endpointCheck", label);
        evidence.putInt("httpStatus", response.code);
        evidence.putInt("businessCode", parsed == null ? -1 : parsed.optInt("code", -1));
        evidence.putInt("itemCount", count);
        evidence.putBoolean("responseEmpty", response.body == null || response.body.isEmpty());
        evidence.putBoolean("structurePresent", model != null);
        getInstrumentation().sendStatus(2, evidence);
        return response.code == 200 && parsed != null && parsed.optInt("code", -1) == 0 && model != null && count > 0;
    }

    private static JSONObject modelBody(String item) throws Exception {
        JSONObject biz = new JSONObject().put("detail_page_version", 0).put("device_level", 3)
                .put("disable_digg_stat", false).put("disable_video_relate_book", false)
                .put("need_all_video_definition", true).put("need_mp4_align", false)
                .put("use_os_player", false).put("use_server_dns", false).put("video_platform", 1024);
        return new JSONObject().put("biz_param", biz).put("mixed_video_id_map", new JSONObject().put("1", new JSONArray().put(item)));
    }
}
