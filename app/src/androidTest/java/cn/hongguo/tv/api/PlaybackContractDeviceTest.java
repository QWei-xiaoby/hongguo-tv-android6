package cn.hongguo.tv.api;

import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import cn.hongguo.tv.account.Account;
import cn.hongguo.tv.media.TrackPicker;
import cn.hongguo.tv.sign.RequestSigner;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Bounded anonymous route comparison, emitting only codes, shape and counts. */
public final class PlaybackContractDeviceTest extends InstrumentationTestCase {
    private Api api;
    private int accepted;
    private int decodable;

    private JSONObject call(String method, String path, Object body) throws Exception {
        try {
            Method invoke = Api.class.getDeclaredMethod(method, String.class,
                    "post".equals(method) ? String.class : Map.class);
            invoke.setAccessible(true);
            return (JSONObject) invoke.invoke(api, path, body);
        } catch (InvocationTargetException failed) {
            Throwable cause = failed.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            throw new Exception("Route failed");
        }
    }

    private void probe(String label, String method, String path, Object input, String vid) {
        Bundle report = new Bundle();
        report.putString("playbackContract", label);
        long started = SystemClock.elapsedRealtime();
        try {
            JSONObject response = call(method, path, input);
            report.putInt("businessCode", response.optInt("code", -1));
            JSONObject data = response.optJSONObject("data");
            report.putBoolean("hasDataObject", data != null);
            report.putBoolean("hasRequestedKey", data != null && data.has(vid));
            report.putBoolean("hasBatchGetMap", data != null && data.has("video_model_data"));
            JSONObject model = Api.findVideoModel(response, vid);
            report.putBoolean("hasExactModel", model != null);
            report.putInt("tracks", Api.trackCount(response));
            if (model != null) {
                accepted++;
                report.putBoolean("hasFallbackApi", !model.optString("fallback_api", "").isEmpty());
                try {
                    TrackPicker.Track track = TrackPicker.pick(model, 1080);
                    if (track != null) {
                        decodable++;
                        report.putBoolean("decodableTrack", true);
                        report.putInt("sourceCount", track.urls.size());
                        report.putBoolean("encryptedTrack", track.encrypted);
                    }
                } catch (Exception unsupported) {
                    report.putString("trackFailureType", unsupported.getClass().getSimpleName());
                }
            }
        } catch (Exception failed) {
            report.putString("requestFailureType", failed.getClass().getSimpleName());
            if(failed instanceof RequestSigner.SigningException)
                report.putString("signingFailureCode", ((RequestSigner.SigningException)failed).getCode());
            String message = String.valueOf(failed.getMessage());
            report.putBoolean("invalidResponseFormat", message.contains("响应格式异常"));
            report.putBoolean("timeout", failed instanceof java.net.SocketTimeoutException);
        }
        report.putLong("elapsedMs", SystemClock.elapsedRealtime() - started);
        report.putBoolean("signerReady", RequestSigner.isReady());
        report.putString("signerInitializationStage", RequestSigner.initializationStage());
        for(Map.Entry<String,Boolean> flag:RequestSigner.initializationFlags().entrySet())
            report.putBoolean(flag.getKey(),flag.getValue());
        report.putString("identityStage", cn.hongguo.tv.account.DeviceIdentity.status());
        report.putBoolean("identityMigrated", cn.hongguo.tv.account.DeviceIdentity.isMigrated());
        getInstrumentation().sendStatus(2, report);
    }

    private String body(String vid, String type, boolean scene) throws Exception {
        JSONObject biz = new JSONObject().put("detail_page_version", 0).put("device_level", 3)
                .put("disable_digg_stat", false).put("disable_video_relate_book", false)
                .put("need_all_video_definition", true).put("need_mp4_align", false)
                .put("use_os_player", false).put("use_server_dns", false).put("video_platform", 1024);
        JSONObject request = new JSONObject().put("biz_param", biz)
                .put("mixed_video_id_map", new JSONObject().put(type, new JSONArray().put(vid)));
        if (scene) request.put("dr_scene", "player");
        return request.toString();
    }

    public void testFirstSearchEpisodeAcrossDeclaredContracts() throws Exception {
        Context context = getInstrumentation().getTargetContext();
        assertEquals("cn.hongguo.tv.qa", context.getPackageName());
        Account account = Account.load(context);
        assertTrue("Only anonymous QA", account.cookie.isEmpty() && account.token.isEmpty());
        api = new Api(context);
        String query = ((android.test.InstrumentationTestRunner) getInstrumentation())
                .getArguments().getString("searchQuery", "你好");
        List<Api.Series> results = SearchProtocol.page(api.search(query)).items;
        assertFalse("Search needs a selectable result", results.isEmpty());
        String series = results.get(0).seriesId;
        JSONArray episodes = Api.parseEpisodes(api.episodes(series), series);
        assertTrue("Selected result needs episodes", episodes.length() > 0);
        String vid = episodes.getJSONObject(0).getString("vid");
        probeAll(vid);
    }

    public void testKnownEpisodeAcrossDeclaredContracts() throws Exception {
        Context context = getInstrumentation().getTargetContext();
        assertEquals("cn.hongguo.tv.qa", context.getPackageName());
        Account account = Account.load(context);
        assertTrue("Only anonymous QA", account.cookie.isEmpty() && account.token.isEmpty());
        api = new Api(context);
        // Same public episode as the existing MobilePlaybackDeviceTest.
        probeAll("7663495632371321880");
    }

    private void probeAll(String vid) throws Exception {
        for (String type : new String[]{"1004", "1"}) {
            probe("scene-type-" + type, "post", "/novel/player/multi_video_model/player/v1", body(vid, type, true), vid);
            probe("plain-type-" + type, "post", "/novel/player/multi_video_model/v1/", body(vid, type, false), vid);
        }
        Map<String, String> single = new LinkedHashMap<>();
        single.put("video_id", vid);
        single.put("need_all_video_definition", "1");
        probe("single-get", "get", "/reading/bookapi/video_tab/video_model/v1/", single, vid);
        Map<String, String> batch = new LinkedHashMap<>();
        // Both ordinary RPC declarations use GetVideoModelRequest.video_id.
        batch.put("video_id", vid);
        batch.put("video_id_type", "0");
        batch.put("video_platform", "1024");
        batch.put("device_level", "1");
        batch.put("need_mp4_align", "0");
        batch.put("use_os_player", "0");
        batch.put("source", "0");
        batch.put("from_video_id", "");
        batch.put("need_all_video_definition", "1");
        probe("batch-get", "get", "/reading/bookapi/video_tab/multi_video_model/v1/", batch, vid);
        Bundle summary = new Bundle();
        summary.putInt("acceptedContracts", accepted);
        summary.putInt("contractsWithDecodableTracks", decodable);
        getInstrumentation().sendStatus(2, summary);
        assertTrue("No declared contract returned the selected episode model", accepted > 0);
        assertTrue("No declared contract returned a decodable track", decodable > 0);
    }
}
