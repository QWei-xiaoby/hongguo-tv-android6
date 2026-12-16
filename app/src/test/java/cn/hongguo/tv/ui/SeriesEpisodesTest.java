package cn.hongguo.tv.ui;

import cn.hongguo.tv.api.Api;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class SeriesEpisodesTest {
    private Api.Series upcoming() {
        Api.Series series = new Api.Series();
        series.seriesId = "7708355462780947518";
        series.title = "预约中的新剧";
        series.cover = "https://example.invalid/cover.jpg";
        series.intro = "即将上线";
        series.episodeCount = 0;
        return series;
    }

    @Test public void missingPlayableDetailIsReportedForResumeRetry() throws Exception {
        JSONObject missing = new JSONObject().put("code", 1020)
                .put("message", "SERIES_NOT_FOUND");
        try {
            SeriesEpisodes.load(id -> missing, upcoming());
            fail("missing detail must remain retryable for resume playback");
        } catch (java.io.IOException expected) { }
        SeriesEpisodes empty = SeriesEpisodes.unavailable(upcoming());
        assertEquals(0, empty.rows.length());
        assertEquals("预约中的新剧", empty.title);
        assertEquals("即将上线", empty.intro);
        assertEquals("https://example.invalid/cover.jpg", empty.cover);
    }

    @Test public void emptyVideoListKeepsRealMetadataAndNoEpisodes() throws Exception {
        JSONObject response = new JSONObject().put("code", 0).put("data", new JSONObject()
                .put("7708355462780947518", new JSONObject().put("video_data", new JSONObject()
                        .put("series_title", "预约中的新剧")
                        .put("series_intro", "官方简介")
                        .put("series_cover", "https://example.invalid/detail.jpg")
                        .put("video_list", new JSONArray()))));
        SeriesEpisodes result = SeriesEpisodes.load(id -> response, upcoming());
        assertEquals(0, result.rows.length());
        assertEquals("预约中的新剧", result.title);
        assertEquals("官方简介", result.intro);
        assertEquals("https://example.invalid/detail.jpg", result.cover);
    }

    @Test public void directEntryWithoutVideoDataWrappingStillLoadsPlayableEpisodes() throws Exception {
        JSONObject response = new JSONObject().put("code", 0).put("data", new JSONObject()
                .put("7708355462780947518", new JSONObject()
                        .put("series_id", "7708355462780947518")
                        .put("title", "直返结构剧集")
                        .put("intro", "直返简介")
                        .put("cover", "https://example.invalid/direct.jpg")
                        .put("video_list", new JSONArray().put(new JSONObject()
                                .put("vid", "11223344").put("vid_index", 1).put("title", "第1集")))));
        SeriesEpisodes result = SeriesEpisodes.load(id -> response, upcoming());
        assertEquals(1, result.rows.length());
        assertEquals("11223344", result.rows.getJSONObject(0).getString("vid"));
        assertEquals("直返结构剧集", result.title);
        assertEquals("直返简介", result.intro);
        assertEquals("https://example.invalid/direct.jpg", result.cover);
    }

    @Test public void mismatchedIdentityInVideoDataIsStillRejected() throws Exception {
        JSONObject response = new JSONObject().put("code", 0).put("data", new JSONObject()
                .put("7708355462780947518", new JSONObject().put("video_data", new JSONObject()
                        .put("series_id", "7708355462780947519")
                        .put("series_title", "错位剧集")
                        .put("video_list", new JSONArray()))));
        try {
            SeriesEpisodes.load(id -> response, upcoming());
            fail("mismatched series identity must not produce detail metadata");
        } catch (java.io.IOException expected) { }
    }

    @Test public void failedLoadStatusIsDistinctFromAnEmptyButSuccessfulDetail() {
        assertEquals("剧集暂时加载失败，请稍后重试。",
                SeriesDialog.episodeStatusText(true, false, 0));
        assertEquals("暂无可播放的剧集。",
                SeriesDialog.episodeStatusText(false, false, 0));
        assertEquals("上次观看的集数暂不可播放，暂无其他可选集数。",
                SeriesDialog.episodeStatusText(false, true, 0));
        assertTrue(SeriesDialog.episodeStatusText(false, false, 2).contains("选择任意一集"));
    }
}
