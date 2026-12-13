package cn.hongguo.tv.api;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.test.InstrumentationTestCase;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.json.JSONArray;
import org.json.JSONObject;
import cn.hongguo.tv.account.Account;
import cn.hongguo.tv.ui.SearchActivity;

/** Guest-only checks through the real signed API and the production search screen. */
public final class SearchLiveDeviceTest extends InstrumentationTestCase {
    private static final String QUERY = "重生";
    private Activity activity;

    @Override protected void setUp() throws Exception {
        super.setUp();
        assertTrue(getInstrumentation().getTargetContext().getPackageName().endsWith(".qa"));
        assertFalse("Live checks require an anonymous QA app", Account.load(getInstrumentation().getTargetContext()).loggedIn());
    }

    private <T> T main(Supplier<T> action) {
        AtomicReference<T> value = new AtomicReference<>();
        getInstrumentation().runOnMainSync(() -> value.set(action.get()));
        return value.get();
    }

    private Object field(String name) {
        try { Field field = SearchActivity.class.getDeclaredField(name); field.setAccessible(true); return field.get(activity); }
        catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }

    public void testSignedSearchReturnsActualSeries() throws Exception {
        JSONObject response = new Api(getInstrumentation().getTargetContext()).search(QUERY);
        Bundle status = new Bundle();
        status.putInt("searchBusinessCode", response.optInt("code", -1));
        JSONArray tabs = response.optJSONArray("search_tabs");
        status.putInt("searchTabCount", tabs == null ? 0 : tabs.length());
        status.putString("searchSource", response.optString("_tv_search_source", "mobile"));
        status.putInt("mobileBusinessCode", response.optInt("_tv_mobile_error_code", response.optInt("code", -1)));
        getInstrumentation().sendStatus(2, status);
        assertEquals("The production search API failed", 0, response.optInt("code", -1));
        assertNotNull("The search response has no tabs", tabs);
        assertTrue("The actual search returned no tabs", tabs.length() > 0);
    }

    public void testProductionSearchScreenDisplaysLiveResults() throws Exception {
        activity = getInstrumentation().startActivitySync(new Intent(getInstrumentation().getTargetContext(), SearchActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        main(() -> { ((EditText) field("input")).setText(QUERY); ((Button) field("go")).performClick(); return null; });
        long deadline = System.currentTimeMillis() + 65000;
        while (System.currentTimeMillis() < deadline) {
            String text = main(() -> ((TextView) field("status")).getText().toString());
            if (!"搜索中…".equals(text)) break;
            Thread.sleep(100);
        }
        String text = main(() -> ((TextView) field("status")).getText().toString());
        assertTrue("Production search did not display matches: " + text, text.startsWith("找到 "));
        assertTrue(main(() -> ((LinearLayout) field("results")).getChildCount() > 0));
    }

    @Override protected void tearDown() throws Exception {
        if (activity != null) main(() -> { activity.finish(); return null; });
        getInstrumentation().waitForIdleSync();
        super.tearDown();
    }
}
