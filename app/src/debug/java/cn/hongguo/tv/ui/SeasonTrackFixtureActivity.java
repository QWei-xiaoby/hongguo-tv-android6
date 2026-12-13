package cn.hongguo.tv.ui;

import android.os.Bundle;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicInteger;
import cn.hongguo.tv.account.Account;
import cn.hongguo.tv.api.Api;
import cn.hongguo.tv.net.Http;

/** Debug transport for the real cross-season track resolver and file preparation. */
public final class SeasonTrackFixtureActivity extends PlayerActivity {
    final AtomicInteger modelRequests = new AtomicInteger();
    final AtomicInteger compatibleRequests = new AtomicInteger();

    @Override protected void onCreate(Bundle saved) {
        if (!getPackageName().endsWith(".qa") || Account.load(this).loggedIn())
            throw new IllegalStateException("Empty QA account required");
        super.onCreate(saved);
        try {
            Api offline = new Api(this);
            Field signer = Api.class.getDeclaredField("signerAdapter"); signer.setAccessible(true);
            signer.set(offline, (Http.Signer) (url, headers, body) -> { throw new IOException("受控离线"); });
            Field api = PlayerActivity.class.getDeclaredField("api"); api.setAccessible(true); api.set(this, offline);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }

    @Override protected JSONArray seasonEpisodes(String sid) throws Exception {
        return new JSONArray().put(new JSONObject().put("vid", vid()).put("num", 1));
    }

    @Override protected JSONObject episodeVideoModel(String vid) throws Exception {
        if (!vid().equals(vid)) throw new IOException("受控离线");
        modelRequests.incrementAndGet();
        return new JSONObject().put("data", new JSONObject().put("video_model", model("bytevc2", "/unsupported.mp4", "720p")));
    }

    @Override protected JSONObject compatibleEpisodeVideoModel(JSONObject original, String vid) throws Exception {
        if (!vid().equals(vid)) throw new IOException("Invalid fixture video");
        int request = compatibleRequests.incrementAndGet();
        boolean failFirst = getIntent().getBooleanExtra("fixture_refresh", false);
        return model("h264", failFirst && request == 1 ? "/expired.mp4" : "/ready.mp4",
                failFirst && request > 1 ? "480p" : "720p");
    }

    private String vid() throws IOException {
        String value = getIntent().getStringExtra("fixture_vid");
        if (value == null || !value.matches("qa-season-track-[0-9]+")) throw new IOException("Invalid fixture video");
        return value;
    }

    private JSONObject model(String codec, String route, String definition) throws Exception {
        String origin = getIntent().getStringExtra("fixture_origin");
        if (origin == null || !origin.matches("http://127\\.0\\.0\\.1:[0-9]+")) throw new IOException("Invalid fixture origin");
        JSONObject meta = new JSONObject().put("codec_type", codec).put("definition", definition)
                .put("vwidth", 320).put("vheight", 180).put("size", getIntent().getLongExtra("fixture_bytes", 0));
        JSONObject track = new JSONObject().put("video_meta", meta).put("main_url", origin + route).put("encrypt", false);
        return new JSONObject().put("video_list", new JSONArray().put(track));
    }
}
