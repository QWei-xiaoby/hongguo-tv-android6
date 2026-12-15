package cn.hongguo.tv.api;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import cn.hongguo.tv.account.DeviceIdentity;
import static org.junit.Assert.*;

public class SeasonDiscoveryTest {
    private JSONObject page(int count, boolean more, String offset) throws Exception {
        JSONArray rows = new JSONArray();
        for (int i = 0; i < count; i++) rows.put(new JSONObject().put("series_id", String.valueOf(12345678 + i))
                .put("title", "春风" + i));
        return new JSONObject().put("code", 0).put("search_tabs", new JSONArray().put(new JSONObject()
                .put("tab_type", 29).put("data", rows).put("has_more", more).put("next_offset", offset)));
    }
    private Api.Series row(String id) { Api.Series s = new Api.Series(); s.seriesId = id; s.title = "春风"; s.episodeCount = 999; return s; }
    @Test public void restrictedMobileUsesWebsiteListOnceAndNeverClaimsComplete() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        JSONObject denied = new JSONObject().put("code", 101144);
        SeasonDiscovery.Result result = SeasonDiscovery.discover("春风", request -> denied, query -> {
            calls.incrementAndGet(); return Arrays.asList(row("12345678"), row("12345678"), row("bad"));
        });
        assertEquals(1, calls.get()); assertFalse(result.complete); assertEquals("official-web", result.source);
        assertEquals(1, result.candidates.size()); assertEquals(0, result.candidates.get(0).episodeCount);
    }
    @Test public void fortyRowsWithMoreAndFourPagesRemainPartial() throws Exception {
        JSONObject many = page(40, true, "40");
        assertFalse(SeasonDiscovery.discover("春风", query -> many, null).complete);
        AtomicInteger calls = new AtomicInteger();
        SeasonDiscovery.Result four = SeasonDiscovery.discover("春风", query -> {
            try { return page(1, true, String.valueOf(calls.incrementAndGet())); }
            catch (Exception e) { throw new IOException("fixture"); }
        }, null);
        assertEquals(4, calls.get()); assertFalse(four.complete);
    }
    @Test public void exactlyFortyWithoutMoreCanCompleteButExtraRowsArePartial() throws Exception {
        JSONObject forty = page(40, false, ""); JSONObject many = page(41, false, "");
        assertTrue(SeasonDiscovery.discover("春风", query -> forty, null).complete);
        SeasonDiscovery.Result truncated = SeasonDiscovery.discover("春风", query -> many, null);
        assertEquals(40, truncated.candidates.size()); assertFalse(truncated.complete);
    }
    @Test public void laterFailurePreservesEarlierRowsAndCycleIsPartial() throws Exception {
        AtomicInteger calls = new AtomicInteger(); JSONObject first = page(1, true, "1");
        SeasonDiscovery.Result result = SeasonDiscovery.discover("春风", query -> {
            if (calls.incrementAndGet() > 1) throw new IOException("fixture-private"); return first;
        }, null);
        assertEquals(1, result.candidates.size()); assertFalse(result.complete);
        SeasonDiscovery.Result cycle = SeasonDiscovery.discover("春风", query -> first, null);
        assertFalse(cycle.complete);
    }
    @Test public void invalidQueryAndTotalFailureUseFixedDiagnostic() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        for (String query : new String[]{"", "\n", "春\n风"}) {
            try { SeasonDiscovery.discover(query, request -> { calls.incrementAndGet(); return null; }, null); fail(); }
            catch (IOException expected) { assertFalse(expected.getMessage().contains("private")); }
        }
        assertEquals(0, calls.get());
        try { SeasonDiscovery.discover("春风", request -> { throw new IOException("private"); },
                query -> { throw new IOException("private"); }); fail(); }
        catch (IOException expected) { assertEquals("剧集季信息暂时不可用，请稍后重试", expected.getMessage()); }
    }
    @Test public void resultCopiesAndBoundsRows() {
        List<Api.Series> many = new ArrayList<>(); for (int i = 0; i < 45; i++) many.add(row(String.valueOf(12345678 + i)));
        SeasonDiscovery.Result result = new SeasonDiscovery.Result(many, true, "mobile");
        many.get(0).title = "caller edit";
        assertFalse(result.complete); assertEquals(40, result.candidates.size()); assertEquals("春风", result.candidates.get(0).title);
    }
    @Test public void incompleteEmptyFirstPageUsesWebsiteButValidEmptyDoesNot() throws Exception {
        JSONObject incomplete = page(0, false, "").put("_tv_search_complete", false);
        AtomicInteger calls = new AtomicInteger();
        SeasonDiscovery.Website website = query -> { calls.incrementAndGet(); return Arrays.asList(row("12345678")); };
        SeasonDiscovery.Result recovered = SeasonDiscovery.discover("春风", query -> incomplete, website);
        assertEquals(1, calls.get()); assertEquals(1, recovered.candidates.size()); assertFalse(recovered.complete);
        JSONObject empty = page(0, false, "");
        assertTrue(SeasonDiscovery.discover("春风", query -> empty, website).complete); assertEquals(1, calls.get());
    }
    @Test public void interruptedMobileDoesNotContinueIntoWebsite() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        try {
            SeasonDiscovery.discover("春风", request -> { Thread.currentThread().interrupt(); throw new IOException("fixture"); },
                    query -> { calls.incrementAndGet(); return Arrays.asList(row("12345678")); });
            fail("Canceled discovery returned candidates");
        } catch (java.io.InterruptedIOException expected) { assertTrue(Thread.currentThread().isInterrupted()); }
        finally { Thread.interrupted(); }
        assertEquals(0, calls.get());
    }
    @Test public void interruptedWebsiteResultIsNotAccepted() throws Exception {
        try {
            SeasonDiscovery.discover("春风", request -> { throw new IOException("fixture"); }, query -> {
                Thread.currentThread().interrupt(); return Arrays.asList(row("12345678"));
            });
            fail("Canceled website result was accepted");
        } catch (java.io.InterruptedIOException expected) { assertTrue(Thread.currentThread().isInterrupted()); }
        finally { Thread.interrupted(); }
    }

    @Test public void suggestionRecoveryKeepsItsActualSourceAfterFullResultFailure() throws Exception {
        AtomicInteger fullCalls = new AtomicInteger(), suggestionCalls = new AtomicInteger();
        SeasonDiscovery.Website website = new SeasonDiscovery.Website() {
            @Override public List<Api.Series> load(String query) throws IOException {
                fullCalls.incrementAndGet(); throw new IOException("fixed full-result fixture");
            }
            @Override public List<Api.Series> loadSuggestions(String query) {
                suggestionCalls.incrementAndGet(); return Arrays.asList(row("12345678"));
            }
        };
        SeasonDiscovery.Result result = SeasonDiscovery.discover("春风",
                request -> { throw new IOException("fixed mobile fixture"); }, website);
        assertEquals(1, fullCalls.get()); assertEquals(1, suggestionCalls.get());
        assertEquals("official-web-suggestion", result.source);
        assertEquals(1, result.candidates.size()); assertFalse(result.complete);
        assertEquals(0, result.candidates.get(0).episodeCount);
    }

    @Test public void onlyUsableFullCandidatesSuppressSuggestionsAndNativeEmptyDoesNotUseEitherRoute() throws Exception {
        JSONObject denied = new JSONObject().put("code", 101144);
        AtomicInteger fullCalls = new AtomicInteger(), suggestionCalls = new AtomicInteger();
        for (boolean valid : new boolean[]{false, true}) {
            SeasonDiscovery.Website website = new SeasonDiscovery.Website() {
                @Override public List<Api.Series> load(String query) {
                    fullCalls.incrementAndGet(); return Arrays.asList(row(valid ? "12345678" : "bad"));
                }
                @Override public List<Api.Series> loadSuggestions(String query) {
                    suggestionCalls.incrementAndGet(); return Arrays.asList(row("23456789"));
                }
            };
            SeasonDiscovery.Result result = SeasonDiscovery.discover("春风", request -> denied, website);
            assertEquals(valid ? "official-web" : "official-web-suggestion", result.source);
            assertEquals(valid ? "12345678" : "23456789", result.candidates.get(0).seriesId);
            assertFalse(result.complete);
            JSONObject empty = page(0, false, "");
            SeasonDiscovery.Result nativeEmpty = SeasonDiscovery.discover("春风", request -> empty, website);
            assertTrue(nativeEmpty.complete); assertEquals("mobile", nativeEmpty.source);
        }
        assertEquals(2, fullCalls.get()); assertEquals(1, suggestionCalls.get());
    }

    @Test public void canceledFullResultCannotAdvanceIntoSuggestions() throws Exception {
        AtomicInteger suggestionCalls = new AtomicInteger();
        SeasonDiscovery.Website website = new SeasonDiscovery.Website() {
            @Override public List<Api.Series> load(String query) throws IOException {
                throw new java.io.InterruptedIOException("fixed canceled fixture");
            }
            @Override public List<Api.Series> loadSuggestions(String query) {
                suggestionCalls.incrementAndGet(); return Arrays.asList(row("12345678"));
            }
        };
        assertThrows(java.io.InterruptedIOException.class, () -> SeasonDiscovery.discover("春风",
                request -> { throw new IOException("fixed mobile fixture"); }, website));
        assertEquals(0, suggestionCalls.get());
    }

    @Test public void validEmptyWebsiteListsRemainPartialAndUnsupportedSuggestionSourcesKeepTheirContract() throws Exception {
        SeasonSearch.Source denied = request -> { throw new IOException("fixed mobile fixture"); };
        SeasonDiscovery.Result fullEmpty = SeasonDiscovery.discover("春风", denied,
                query -> java.util.Collections.emptyList());
        assertFalse(fullEmpty.complete); assertTrue(fullEmpty.candidates.isEmpty());
        assertEquals("official-web", fullEmpty.source);
        SeasonDiscovery.Website suggestionsEmpty = new SeasonDiscovery.Website() {
            @Override public List<Api.Series> load(String query) throws IOException {
                throw new IOException("fixed full-result fixture");
            }
            @Override public List<Api.Series> loadSuggestions(String query) {
                return java.util.Collections.emptyList();
            }
        };
        SeasonDiscovery.Result result = SeasonDiscovery.discover("春风", denied, suggestionsEmpty);
        assertFalse(result.complete); assertTrue(result.candidates.isEmpty());
        assertEquals("official-web-suggestion", result.source);
        assertThrows(IOException.class, () -> SeasonDiscovery.discover("春风", denied,
                query -> { throw new IOException("fixed result-only failure"); }));
    }

    @Test public void uncommittedIdentityNeverFallsBackToWebsiteOrSuggestions() throws Exception {
        DeviceIdentity.IdentityNotReadyException pending =
                new DeviceIdentity.IdentityNotReadyException("LEGACY_VALIDATE");
        AtomicInteger websiteCalls = new AtomicInteger();
        SeasonDiscovery.Website website = new SeasonDiscovery.Website() {
            @Override public List<Api.Series> load(String query) {
                websiteCalls.incrementAndGet(); return Arrays.asList(row("12345678"));
            }
            @Override public List<Api.Series> loadSuggestions(String query) {
                websiteCalls.incrementAndGet(); return Arrays.asList(row("23456789"));
            }
        };
        try {
            SeasonDiscovery.discover("春风", request -> { throw pending; }, website);
            fail("Identity readiness must not be hidden by season website fallback");
        } catch (DeviceIdentity.IdentityNotReadyException actual) {
            assertSame(pending, actual);
            assertEquals("设备身份初始化中，请重试", actual.getMessage());
            assertEquals("LEGACY_VALIDATE", actual.reason());
        }
        assertEquals(0, websiteCalls.get());
    }
}
