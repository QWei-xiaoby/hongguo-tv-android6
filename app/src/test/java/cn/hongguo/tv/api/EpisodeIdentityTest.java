package cn.hongguo.tv.api;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

/** Episode lists may only be taken from the series that the user requested. */
public final class EpisodeIdentityTest {
    private static final String REQUESTED = "12345678", OTHER = "87654321";

    private static JSONObject entry(String seriesId, String videoId) throws Exception {
        JSONObject video = new JSONObject().put("video_list", new JSONArray().put(
                new JSONObject().put("vid", videoId).put("vid_index", 1)));
        if (seriesId != null) video.put("series_id", seriesId);
        return new JSONObject().put("video_data", video);
    }

    private static JSONObject reply(JSONObject data) throws Exception {
        return new JSONObject().put("code", 0).put("data", data);
    }

    @Test public void readsRequestedSeriesWhenAnotherEntryAppearsFirst() throws Exception {
        JSONObject response = reply(new JSONObject().put(OTHER, entry(OTHER, "88776655"))
                .put(REQUESTED, entry(REQUESTED, "11223344")));
        assertEquals("11223344", Api.parseEpisodes(response, REQUESTED).getJSONObject(0).getString("vid"));
    }

    @Test public void missingRequestedSeriesNeverUsesAnUnrelatedFirstEntry() throws Exception {
        JSONObject response = reply(new JSONObject().put(OTHER, entry(OTHER, "88776655")));
        assertEquals("An omitted series must not open a different series", 0, Api.parseEpisodes(response, REQUESTED).length());
    }

    @Test public void legacyEnvelopeIsUsableOnlyWhenItsMetadataMatchesTheRequestedSeries() throws Exception {
        JSONObject response = reply(new JSONObject().put("entry", entry(REQUESTED, "11223344")));
        assertEquals("11223344", Api.parseEpisodes(response, REQUESTED).getJSONObject(0).getString("vid"));
    }

    @Test public void conflictingNestedIdentityNeverOverridesTheRequestedKey() throws Exception {
        JSONObject response = reply(new JSONObject().put(REQUESTED, entry(OTHER, "88776655")));
        assertEquals(0, Api.parseEpisodes(response, REQUESTED).length());
    }

    @Test public void unidentifiedLegacyEnvelopeIsNotEvidenceOfTheRequestedSeries() throws Exception {
        JSONObject response = reply(new JSONObject().put("entry", entry(null, "88776655")));
        assertEquals(0, Api.parseEpisodes(response, REQUESTED).length());
    }

    @Test public void businessFailureCannotPublishStaleEpisodeData() throws Exception {
        JSONObject response = reply(new JSONObject().put(REQUESTED, entry(REQUESTED, "11223344"))).put("code", 100103);
        assertEquals(0, Api.parseEpisodes(response, REQUESTED).length());
    }
}
