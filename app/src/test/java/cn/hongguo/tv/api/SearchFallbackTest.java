package cn.hongguo.tv.api;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import cn.hongguo.tv.account.DeviceIdentity;
import static org.junit.Assert.*;

public class SearchFallbackTest {
    private static JSONObject mobile(JSONObject... rows) throws Exception {
        JSONArray data = new JSONArray(); for (JSONObject row : rows) data.put(row);
        return new JSONObject().put("code", 0).put("search_tabs", new JSONArray().put(
                new JSONObject().put("tab_type", 29).put("data", data)));
    }
    private static Api.Series candidate(String id, String title) {
        Api.Series item = new Api.Series(); item.seriesId = id; item.title = title;
        item.episodeCount = 999; return item;
    }
    private static SeasonMatcher.Metadata detail(String id, String title) throws Exception {
        return SeasonMatcher.Metadata.fromIdentity(id, new JSONObject().put("series_id", id)
                .put("series_title", title).put("total_episode", 23).put("series_cover", "https://fixture.invalid/public.png"));
    }

    @Test public void restrictedMobileSearchCanReturnOnlyIndependentlyVerifiedWebsiteSeries() throws Exception {
        JSONObject denied = new JSONObject().put("code", 101144).put("message", "private mobile fixture");
        List<Api.Series> rows = new ArrayList<>(); rows.add(candidate("12345678", "website title"));
        rows.add(candidate("23456789", "unverified row")); rows.add(candidate("12345678", "duplicate"));
        rows.add(candidate("invalid", "wrong identity"));
        Map<String, SeasonMatcher.Metadata> details = Collections.singletonMap("12345678", detail("12345678", "official title"));
        AtomicInteger websiteCalls = new AtomicInteger(), detailCalls = new AtomicInteger();
        JSONObject response = SearchFallback.search("合成查询", query -> denied, query -> {
            websiteCalls.incrementAndGet(); return rows;
        }, ids -> {
            detailCalls.incrementAndGet(); assertEquals(java.util.Arrays.asList("12345678", "23456789"), ids);
            return details;
        });
        SearchProtocol.Page page = SearchProtocol.page(response);
        assertEquals(1, page.items.size()); assertEquals("12345678", page.items.get(0).seriesId);
        assertEquals("official title", page.items.get(0).title); assertEquals(23, page.items.get(0).episodeCount);
        assertEquals("official-web", response.optString("_tv_search_source"));
        assertEquals(101144, response.optInt("_tv_mobile_error_code"));
        assertFalse(response.optBoolean("_tv_search_complete", true));
        assertFalse(response.toString().contains("private mobile fixture"));
        assertEquals(1, websiteCalls.get()); assertEquals(1, detailCalls.get());
    }

    @Test public void nativeSuccessAndValidEmptyResultsNeverCallWebsiteOrDetails() throws Exception {
        for (JSONObject response : new JSONObject[]{mobile(), mobile(new JSONObject().put("series_id", "12345678").put("title", "原生结果"))}) {
            JSONObject result = SearchFallback.search("合成查询", query -> response,
                    query -> { fail("website should not be used"); return null; },
                    ids -> { fail("details should not be used"); return null; });
            assertSame(response, result);
        }
    }

    @Test public void verifiedSuggestionsRemainSelectableWhenMobileAndFullWebsiteAreUnavailable() throws Exception {
        AtomicInteger suggestionCalls = new AtomicInteger();
        SearchFallback.Website website = new SearchFallback.Website() {
            @Override public List<Api.Series> load(String query) throws IOException {
                throw new IOException("full website fixture unavailable");
            }
            public List<Api.Series> loadSuggestions(String query) {
                suggestionCalls.incrementAndGet();
                return Collections.singletonList(candidate("12345678", "website candidate"));
            }
        };
        JSONObject denied = new JSONObject().put("code", 101144);
        Map<String, SeasonMatcher.Metadata> metadata = Collections.singletonMap("12345678", detail("12345678", "确认作品"));
        JSONObject result = SearchFallback.search("你好", query -> denied, website, ids -> metadata);
        SearchProtocol.Page page = SearchProtocol.page(result);
        assertEquals(1, page.items.size()); assertEquals("确认作品", page.items.get(0).title);
        assertEquals("official-web-suggestion", result.optString("_tv_search_source"));
        assertEquals(8, result.optInt("_tv_search_limit"));
        assertFalse(page.complete); assertFalse(page.hasMore);
        assertEquals(1, suggestionCalls.get());
    }

    @Test public void verifiedFullWebsiteResultNeverCallsTheSuggestionRoute() throws Exception {
        JSONObject denied = new JSONObject().put("code", 101144);
        Map<String, SeasonMatcher.Metadata> metadata = Collections.singletonMap("12345678", detail("12345678", "完整官网作品"));
        AtomicInteger detailCalls = new AtomicInteger();
        SearchFallback.Website website = new SearchFallback.Website() {
            @Override public List<Api.Series> load(String query) {
                return Collections.singletonList(candidate("12345678", "完整结果候选"));
            }
            @Override public List<Api.Series> loadSuggestions(String query) {
                fail("Verified complete website results must not request autocomplete");
                return Collections.emptyList();
            }
        };
        JSONObject response = SearchFallback.search("你好", query -> denied, website, ids -> {
            detailCalls.incrementAndGet(); return metadata;
        });
        assertEquals("official-web", response.optString("_tv_search_source"));
        assertEquals(10, response.optInt("_tv_search_limit"));
        assertEquals(1, detailCalls.get());
        assertEquals("完整官网作品", SearchProtocol.page(response).items.get(0).title);
    }

    @Test public void suggestionDetailsUseOneEightIdBatchAndIsolateBadNeighbors() throws Exception {
        List<Api.Series> candidates = new ArrayList<>();
        candidates.add(candidate("invalid", "错误身份")); candidates.add(candidate("87654321", " "));
        JSONObject data = new JSONObject();
        for (int index = 0; index < 20; index++) {
            String id = String.valueOf(12345678 + index);
            candidates.add(candidate(id, "候选")); candidates.add(candidate(id, "重复候选"));
            JSONObject video = new JSONObject().put("series_title", "官方作品" + index).put("total_episode", 23);
            if (index == 1) video.put("series_id", "99999999");
            else if (index == 2) video.put("series_title", " ");
            else video.put("series_id", id);
            data.put(id, new JSONObject().put("video_data", video));
        }
        JSONObject metadata = new JSONObject().put("code", 0).put("data", data);
        JSONObject denied = new JSONObject().put("code", 101144);
        AtomicInteger batches = new AtomicInteger();
        SearchFallback.Website website = new SearchFallback.Website() {
            @Override public List<Api.Series> load(String query) { return Collections.emptyList(); }
            @Override public List<Api.Series> loadSuggestions(String query) { return candidates; }
        };
        JSONObject response = SearchFallback.search("你好", query -> denied, website, ids -> {
            batches.incrementAndGet(); assertEquals(8, ids.size());
            assertEquals("12345678", ids.get(0)); assertEquals("12345685", ids.get(7));
            return Api.verifiedSearchDetails(ids, metadata);
        });
        SearchProtocol.Page page = SearchProtocol.page(response);
        assertEquals(1, batches.get()); assertEquals(6, page.items.size());
        assertEquals("official-web-suggestion", response.optString("_tv_search_source"));
        assertFalse(page.complete); assertFalse(page.hasMore);
        for (Api.Series result : page.items) {
            assertEquals(23, result.episodeCount); assertTrue(result.title.startsWith("官方作品"));
            assertNotEquals("12345679", result.seriesId); assertNotEquals("12345680", result.seriesId);
        }
    }

    @Test public void badEmptyTextOnlyOrUnverifiedSuggestionsPreserveTheOriginalFailure() throws Exception {
        IOException original = new IOException("fixed original failure");
        Map<String, SeasonMatcher.Metadata> mismatched = Collections.singletonMap("12345678", detail("23456789", "错位作品"));
        for (int variant = 0; variant < 7; variant++) {
            final int mode = variant;
            AtomicInteger detailCalls = new AtomicInteger();
            SearchFallback.Website website = new SearchFallback.Website() {
                @Override public List<Api.Series> load(String query) throws IOException { throw new IOException("full fixture"); }
                @Override public List<Api.Series> loadSuggestions(String query) throws IOException {
                    if (mode == 0) throw new IOException("suggestion fixture");
                    if (mode == 1) return Collections.emptyList();
                    if (mode == 2) return null;
                    if (mode == 3) return Collections.singletonList(candidate("invalid", "文字建议"));
                    if (mode == 4) return Collections.singletonList(candidate("12345678", " "));
                    return Collections.singletonList(candidate("12345678", "候选"));
                }
            };
            try {
                SearchFallback.search("你好", query -> { throw original; }, website, ids -> {
                    detailCalls.incrementAndGet(); return mode == 6 ? mismatched : Collections.emptyMap();
                });
                fail("Unusable suggestion path hid original failure");
            } catch (IOException actual) { assertSame(original, actual); }
            assertEquals(mode >= 5 ? 1 : 0, detailCalls.get());
        }
    }

    @Test public void interruptedMobileWebsiteOrDetailsNeverContinueToAnotherFallback() throws Exception {
        JSONObject denied = new JSONObject().put("code", 101144);
        for (int variant = 0; variant < 4; variant++) {
            final int mode = variant;
            InterruptedIOException interrupted = new InterruptedIOException("fixed interrupted fixture");
            AtomicInteger webCalls = new AtomicInteger(), suggestionCalls = new AtomicInteger();
            SearchFallback.Website website = new SearchFallback.Website() {
                @Override public List<Api.Series> load(String query) throws IOException {
                    webCalls.incrementAndGet();
                    if (mode == 1) throw interrupted;
                    if (mode == 2) return Collections.singletonList(candidate("12345678", "作品"));
                    throw new IOException("full fixture");
                }
                @Override public List<Api.Series> loadSuggestions(String query) throws IOException {
                    suggestionCalls.incrementAndGet(); throw interrupted;
                }
            };
            IOException actual = assertThrows(InterruptedIOException.class, () -> SearchFallback.search("爱情", query -> {
                if (mode == 0) throw interrupted;
                return denied;
            }, website, ids -> { throw interrupted; }));
            assertSame(interrupted, actual);
            assertEquals(mode == 0 ? 0 : 1, webCalls.get());
            assertEquals(mode == 3 ? 1 : 0, suggestionCalls.get());
        }
    }

    @Test public void successfulFallbackNeverBorrowsAnUnverifiedCountOrMissingMetadata() throws Exception {
        Map<String, SeasonMatcher.Metadata> metadata = new LinkedHashMap<>();
        metadata.put("12345678", detail("12345678", "确认作品"));
        metadata.put("23456789", SeasonMatcher.Metadata.fromIdentity("23456789", new JSONObject()
                .put("series_id", "23456789").put("series_title", "集数未确认")));
        JSONObject result = SearchFallback.search("合成查询", query -> { throw new IOException("mobile"); },
                query -> java.util.Arrays.asList(candidate("12345678", "候选"), candidate("23456789", "候选")), ids -> metadata);
        SearchProtocol.Page page = SearchProtocol.page(result);
        assertEquals(1, page.items.size()); assertEquals(23, page.items.get(0).episodeCount);
        assertFalse("Website subset must not claim complete mobile pagination", page.complete);
        assertFalse(page.hasMore);
    }

    @Test public void malformedOrMissingDetailEntryDoesNotDiscardVerifiedNeighbors() throws Exception {
        List<String> ids = java.util.Arrays.asList("12345678", "23456789", "34567890", "45678901");
        JSONObject data = new JSONObject().put("12345678", new JSONObject().put("video_data", new JSONObject()
                .put("series_id", "12345678").put("series_title", "确认作品").put("total_episode", 23)))
                .put("23456789", new JSONObject().put("video_data", new JSONObject().put("series_title", " ")))
                .put("34567890", new JSONObject().put("video_data", new JSONObject()
                        .put("series_id", "99999999").put("series_title", "错位详情")));
        Map<String, SeasonMatcher.Metadata> metadata = Api.verifiedSearchDetails(ids,
                new JSONObject().put("code", 0).put("data", data));
        assertEquals(Collections.singleton("12345678"), metadata.keySet());
        assertEquals(23, metadata.get("12345678").series.episodeCount);
    }

    @Test public void unavailableEmptyMalformedOrUnverifiedWebsiteDoesNotHideTheOriginalRestriction() throws Exception {
        JSONObject denied = new JSONObject().put("code", 101144);
        for (int variant = 0; variant < 4; variant++) {
            final int mode = variant;
            try {
                SearchFallback.search("合成查询", query -> denied, query -> {
                    if (mode == 0) throw new IOException("private website fixture");
                    if (mode == 1) return Collections.emptyList();
                    if (mode == 2) return null;
                    return Collections.singletonList(candidate("12345678", "候选"));
                }, ids -> Collections.emptyMap());
                fail("No verified fallback should return success");
            } catch (SearchProtocol.SearchException original) {
                assertEquals(101144, original.getCode()); assertFalse(original.getMessage().contains("private"));
            }
        }
    }

    @Test public void detailsFailureOrIdentityMismatchPreservesOriginalNetworkFailure() throws Exception {
        IOException original = new IOException("fixed mobile failure");
        for (boolean failedDetails : new boolean[]{true, false}) {
            try {
                SearchFallback.search("合成查询", query -> { throw original; },
                        query -> Collections.singletonList(candidate("12345678", "候选")), ids -> {
                            if (failedDetails) throw new IOException("private metadata fixture");
                            try { return Collections.singletonMap("12345678", detail("23456789", "错位详情")); }
                            catch (Exception error) { throw new IOException("fixture"); }
                        });
                fail("Unverified fallback was accepted");
            } catch (IOException actual) { assertSame(original, actual); }
        }
    }

    @Test public void fallbackMetadataWorkIsBoundedAndBadInputDoesNotUseAnyTransport() throws Exception {
        JSONObject denied = new JSONObject().put("code", 101144);
        List<Api.Series> rows = new ArrayList<>(); Map<String, SeasonMatcher.Metadata> metadata = new LinkedHashMap<>();
        for (int index = 0; index < 45; index++) {
            String id = String.valueOf(12345678 + index); rows.add(candidate(id, "候选")); metadata.put(id, detail(id, "作品"));
        }
        AtomicInteger requests = new AtomicInteger();
        JSONObject result = SearchFallback.search(" 合成查询 ", query -> denied, query -> {
            assertEquals("合成查询", query); return rows;
        }, ids -> { requests.incrementAndGet(); assertEquals(10, ids.size()); return metadata; });
        assertEquals(10, SearchProtocol.page(result).items.size()); assertEquals(1, requests.get());
        for (String invalid : new String[]{null, "", "   ", "a\nb", String.join("", Collections.nCopies(81, "a"))}) {
            try {
                SearchFallback.search(invalid, query -> { fail("invalid mobile request"); return null; },
                        query -> { fail("invalid website request"); return null; }, ids -> { fail("invalid detail request"); return null; });
                fail("invalid query accepted");
            } catch (IOException expected) { }
        }
    }

    @Test public void identityNotReadyFromMobileIsNeverConvertedIntoOfficialWebsiteResults() throws Exception {
        DeviceIdentity.IdentityNotReadyException pending =
                new DeviceIdentity.IdentityNotReadyException("PENDING_REGISTER");
        AtomicInteger websiteCalls = new AtomicInteger(), suggestionCalls = new AtomicInteger();
        SearchFallback.Website website = new SearchFallback.Website() {
            @Override public List<Api.Series> load(String query) throws IOException {
                websiteCalls.incrementAndGet();
                return Collections.singletonList(candidate("12345678", "候选"));
            }
            @Override public List<Api.Series> loadSuggestions(String query) throws IOException {
                suggestionCalls.incrementAndGet();
                return Collections.singletonList(candidate("12345678", "建议"));
            }
        };
        try {
            SearchFallback.search("你好", query -> { throw pending; }, website,
                    ids -> Collections.emptyMap());
            fail("Identity readiness must not be masked as an official website result");
        } catch (DeviceIdentity.IdentityNotReadyException actual) {
            assertSame(pending, actual);
            assertEquals("设备身份初始化中，请重试", actual.getMessage());
            assertEquals("PENDING_REGISTER", actual.reason());
        }
        assertEquals(0, websiteCalls.get());
        assertEquals(0, suggestionCalls.get());
    }

    @Test public void identityNotReadyDuringDetailVerificationAlsoStopsSuggestions() throws Exception {
        DeviceIdentity.IdentityNotReadyException pending =
                new DeviceIdentity.IdentityNotReadyException("LEGACY_VALIDATE");
        AtomicInteger suggestionCalls = new AtomicInteger();
        SearchFallback.Website website = new SearchFallback.Website() {
            @Override public List<Api.Series> load(String query) {
                return Collections.singletonList(candidate("12345678", "候选"));
            }
            @Override public List<Api.Series> loadSuggestions(String query) {
                suggestionCalls.incrementAndGet();
                return Collections.singletonList(candidate("12345678", "建议"));
            }
        };
        try {
            SearchFallback.search("你好", query -> { throw new IOException("mobile fixture"); },
                    website, ids -> { throw pending; });
            fail("Identity readiness during details must not fall through to suggestions");
        } catch (DeviceIdentity.IdentityNotReadyException actual) {
            assertSame(pending, actual);
            assertEquals("LEGACY_VALIDATE", actual.reason());
        }
        assertEquals(0, suggestionCalls.get());
    }
}
