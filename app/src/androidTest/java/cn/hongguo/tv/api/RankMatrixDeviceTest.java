package cn.hongguo.tv.api;

import android.test.InstrumentationTestCase;
import cn.hongguo.tv.sign.RequestSigner;
import java.util.ArrayList;
import java.util.List;

/** Board matrix: every official board across all four content types. */
public class RankMatrixDeviceTest extends InstrumentationTestCase {
    public void testMatrix() throws Exception {
        android.content.Context ctx = getInstrumentation().getTargetContext();
        RequestSigner.bind(ctx);
        Api api = new Api(ctx);
        String[][] combos = {
                {"series","recommend", "99"},{"series","new", "99"},
                {"comic","recommend", "99"},{"comic","hot", "99"},{"comic","new", "99"},
                {"comic","subscribe", "90"},{"comic","hot_search", "99"},
                {"short_play","recommend", "95"},{"short_play","hot", "99"},
                {"short_play","new", "99"},{"short_play","subscribe", "90"},
                {"short_play","hot_search", "99"},{"short_play","must_watch", "45"},
                {"short_play","followed", "45"},
                {"ai_series","recommend", "99"},{"ai_series","hot", "99"},
                {"ai_series","new", "99"},{"ai_series","subscribe", "90"},
                {"ai_series","hot_search", "99"},{"ai_series","must_watch", "55"},
                {"ai_series","followed", "99"}
        };
        List<String> failures = new ArrayList<>();
        StringBuilder summary = new StringBuilder();
        for (String[] combo : combos) {
            try {
                List<Api.Series> rows = api.rank(combo[0], combo[1], 99);
                summary.append(combo[0]).append('/').append(combo[1]).append('=').append(rows.size()).append(' ');
                int expected = Integer.parseInt(combo[2]);
                if (rows.size() < expected) failures.add(combo[0] + "/" + combo[1] + " only " + rows.size()
                        + " expected " + expected);
                for (int i = 0; i < rows.size(); i++)
                    if (rows.get(i).rank != i + 1) failures.add(combo[0] + "/" + combo[1] + " rank broken at " + i);
            } catch (Exception e) {
                failures.add(combo[0] + "/" + combo[1] + " " + e.getMessage());
            }
        }
        android.util.Log.i("HgMatrix", summary.toString());
        assertTrue("榜单深度不足: " + failures, failures.isEmpty());
    }
}
