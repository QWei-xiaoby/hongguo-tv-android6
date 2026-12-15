package cn.hongguo.tv.api;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import cn.hongguo.tv.account.DeviceIdentity;

/** Bounded discovery only. Every candidate still needs independent official detail verification. */
public final class SeasonDiscovery {
    public interface Website {
        List<Api.Series> load(String query) throws IOException;
        default List<Api.Series> loadSuggestions(String query) throws IOException {
            // Existing result-only sources do not implement autocomplete.
            // A null return is distinct from a successful empty suggestion list.
            return null;
        }
    }
    private SeasonDiscovery() { }

    public static final class Result {
        public final List<Api.Series> candidates;
        public final boolean complete;
        public final String source;
        public Result(List<Api.Series> candidates, boolean complete, String source) {
            List<Api.Series> copy = new ArrayList<>(); Set<String> seen = new HashSet<>();
            boolean valid = candidates != null;
            if (candidates != null) for (Api.Series row : candidates) {
                if (row == null || !SeasonMatcher.validId(row.seriesId) || row.title == null || row.title.trim().isEmpty()) {
                    valid = false; continue;
                }
                if (!seen.add(row.seriesId)) continue;
                if (copy.size() == 40) { valid = false; break; }
                Api.Series item = SeasonMatcher.copySeries(row); item.episodeCount = 0;
                copy.add(item);
            }
            this.candidates = Collections.unmodifiableList(copy);
            this.complete = complete && valid;
            this.source = "official-web-suggestion".equals(source) ? source
                    : "official-web".equals(source) ? source : "mobile";
        }
    }

    public static Result discover(String query, SeasonSearch.Source mobile, Website website) throws IOException {
        String text = query == null ? "" : query.trim();
        if (text.isEmpty() || text.length() > 80 || mobile == null) throw SeasonMatcher.unavailable();
        for (int i = 0; i < text.length(); i++) if (Character.isISOControl(text.charAt(i))) throw SeasonMatcher.unavailable();
        List<Api.Series> rows = new ArrayList<>(); Set<String> seen = new HashSet<>(), cursors = new HashSet<>();
        String offset = "0", passback = "", searchId = "";
        cursors.add(SearchProtocol.cursorKey(offset, passback, searchId));
        boolean complete = false;
        for (int page = 0; page < 4; page++) {
            checkCanceled(null);
            SearchProtocol.Page result;
            try {
                result = SearchProtocol.page(mobile.load(SearchProtocol.query(text, offset, passback, searchId)));
                checkCanceled(null);
            }
            catch (DeviceIdentity.IdentityNotReadyException error) {
                throw error;
            }
            catch (IOException failure) {
                checkCanceled(failure);
                if (rows.isEmpty()) {
                    return website(text, website);
                }
                break;
            }
            boolean truncated = false;
            for (Api.Series item : result.items) if (seen.add(item.seriesId)) {
                if (rows.size() == 40) { truncated = true; break; }
                rows.add(item);
            }
            if (!result.complete && rows.isEmpty()) return website(text, website);
            if (!result.complete || truncated) break;
            if (!result.hasMore) { complete = true; break; }
            if (rows.size() == 40) break;
            String nextPassback = result.passback.isEmpty() ? passback : result.passback;
            String nextSearchId = result.searchId.isEmpty() ? searchId : result.searchId;
            if (result.rawCount == 0 || result.nextOffset.isEmpty()
                    || !cursors.add(SearchProtocol.cursorKey(result.nextOffset, nextPassback, nextSearchId))) break;
            offset = result.nextOffset; passback = nextPassback; searchId = nextSearchId;
        }
        return new Result(rows, complete, "mobile");
    }

    private static Result website(String text, Website website) throws IOException {
        checkCanceled(null);
        if (website == null) throw SeasonMatcher.unavailable();
        Result full = null;
        try {
            List<Api.Series> rows = website.load(text);
            checkCanceled(null);
            if (rows != null) {
                full = new Result(rows, false, "official-web");
                if (!full.candidates.isEmpty()) return full;
            }
        } catch (DeviceIdentity.IdentityNotReadyException error) {
            throw error;
        } catch (IOException unavailable) { checkCanceled(unavailable); }
        try {
            List<Api.Series> rows = website.loadSuggestions(text);
            checkCanceled(null);
            if (rows != null) return new Result(rows, false, "official-web-suggestion");
            if (full != null) return full;
            throw SeasonMatcher.unavailable();
        } catch (DeviceIdentity.IdentityNotReadyException error) {
            throw error;
        } catch (IOException unavailable) { checkCanceled(unavailable); throw SeasonMatcher.unavailable(); }
    }

    private static void checkCanceled(IOException error) throws java.io.InterruptedIOException {
        if (Thread.currentThread().isInterrupted() || error instanceof java.io.InterruptedIOException
                && !(error instanceof java.net.SocketTimeoutException))
            throw new java.io.InterruptedIOException("季信息读取已取消");
    }
}
