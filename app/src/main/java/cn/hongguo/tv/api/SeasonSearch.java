package cn.hongguo.tv.api;

import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import cn.hongguo.tv.account.DeviceIdentity;

/** 搜索分页与候选解析的只读边界，便于在无网络 JVM 中验证官方数据形状。 */
public final class SeasonSearch {
    public interface Source { JSONObject load(Map<String, String> query) throws IOException; }
    private SeasonSearch() { }

    public static List<Api.Series> find(String query, Source source) throws IOException {
        if (query == null || query.trim().isEmpty() || query.length() > 80 || source == null) throw SeasonMatcher.unavailable();
        List<Api.Series> out = new ArrayList<>(); Set<String> seen = new HashSet<>();
        String offset = "0", passback = "", searchId = "";
        Set<String> cursors = new HashSet<>();
        cursors.add(SearchProtocol.cursorKey(offset, passback, searchId));
        for (int page = 0; page < 4; page++) {
            SearchProtocol.Page result;
            try { result = SearchProtocol.page(source.load(SearchProtocol.query(query, offset, passback, searchId))); }
            catch (DeviceIdentity.IdentityNotReadyException error) { throw error; }
            catch (IOException error) { throw SeasonMatcher.unavailable(); }
            if (!result.complete) throw SeasonMatcher.unavailable();
            for (Api.Series series : result.items) {
                if (out.size() >= 40) break;
                if (seen.add(series.seriesId)) {
                    // Search counts are evidence of a video row, never the season's verified total.
                    series.episodeCount = 0;
                    out.add(series);
                }
            }
            if (out.size() >= 40 || !result.hasMore) break;
            String nextPassback = result.passback.isEmpty() ? passback : result.passback;
            String nextSearchId = result.searchId.isEmpty() ? searchId : result.searchId;
            if (result.rawCount == 0 || result.nextOffset.isEmpty()
                    || !cursors.add(SearchProtocol.cursorKey(result.nextOffset, nextPassback, nextSearchId))) {
                throw SeasonMatcher.unavailable();
            }
            offset = result.nextOffset; passback = nextPassback; searchId = nextSearchId;
        }
        return out;
    }
}
