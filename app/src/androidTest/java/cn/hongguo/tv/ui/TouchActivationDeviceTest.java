package cn.hongguo.tv.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import android.text.InputType;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Exercises the real touch path with UiAutomation-injected MotionEvents.
 * performClick() does not exercise the touch-mode focus acquisition that
 * previously swallowed the first tap on a phone.
 */
public final class TouchActivationDeviceTest extends InstrumentationTestCase {
    private Activity activity;
    private AlertDialog dialog;

    @Override protected void setUp() throws Exception {
        super.setUp();
        Context context = getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".qa"));
        QaAccountFixture.requireAnonymous(context);
        getInstrumentation().setInTouchMode(true);
        getInstrumentation().waitForIdleSync();
    }

    @Override protected void tearDown() throws Exception {
        try {
            if (dialog != null) {
                final AlertDialog current = dialog;
                dialog = null;
                main(() -> {
                    if (current.isShowing()) current.dismiss();
                    return null;
                });
            }
            if (activity != null) {
                final Activity current = activity;
                activity = null;
                main(() -> {
                    if (!current.isDestroyed()) current.finish();
                    return null;
                });
                await("测试 Activity 未退出", 10000, current::isDestroyed);
            }
        } finally {
            getInstrumentation().resetInTouchMode();
            getInstrumentation().waitForIdleSync();
            super.tearDown();
        }
    }

    public void testUnfocusedButtonAndCardFirstTapClicksOnce() throws Exception {
        openLibraryHost();
        Fixture fixture = installFixture();

        tapView(fixture.button);
        await("未聚焦按钮首击没有触发 click", 5000, () -> fixture.buttonClicks.get() == 1);
        assertTrue("首击后按钮未获得焦点", main(fixture.button::isFocused));

        tapView(fixture.button);
        await("已聚焦按钮再次点击未触发", 5000, () -> fixture.buttonClicks.get() == 2);

        focusAnchor(fixture);
        tapView(fixture.cardChild);
        await("未聚焦卡片首击没有触发 click", 5000, () -> fixture.cardClicks.get() == 1);
        assertTrue("首击后卡片未获得焦点", main(fixture.card::isFocused));

        tapView(fixture.cardChild);
        await("已聚焦卡片再次点击未触发", 5000, () -> fixture.cardClicks.get() == 2);
    }

    public void testAlreadyFocusedTapClicksExactlyOnce() throws Exception {
        openLibraryHost();
        Fixture fixture = installFixture();
        main(() -> {
            fixture.button.requestFocus();
            return null;
        });
        await("目标按钮未能预先聚焦", 3000, fixture.button::isFocused);

        tapView(fixture.button);
        await("已聚焦按钮点击次数异常", 5000, () -> fixture.buttonClicks.get() == 1);
    }

    public void testDragCancelAndMultiTouchDoNotClick() throws Exception {
        openLibraryHost();
        Fixture fixture = installFixture();

        focusAnchor(fixture);
        dragAcross(fixture.button);
        SystemClock.sleep(150);
        assertEquals("拖动被误判为点击", 0, fixture.buttonClicks.get());

        focusAnchor(fixture);
        injectSingleGesture(fixture.button, true);
        SystemClock.sleep(150);
        assertEquals("取消手势被误判为点击", 0, fixture.buttonClicks.get());

        focusAnchor(fixture);
        injectTwoPointerGesture(fixture.button);
        SystemClock.sleep(150);
        assertEquals("多指手势被误判为点击", 0, fixture.buttonClicks.get());

        focusAnchor(fixture);
        tapView(fixture.button);
        await("异常手势后未恢复首击", 5000, () -> fixture.buttonClicks.get() == 1);
    }

    public void testDialogControlFirstTapClicksOnce() throws Exception {
        openLibraryHost();
        final Fixture fixture = new Fixture();
        main(() -> {
            LinearLayout page = new LinearLayout(activity);
            page.setOrientation(LinearLayout.HORIZONTAL);
            page.setGravity(Gravity.CENTER);
            page.setPadding(dp(24), dp(24), dp(24), dp(24));
            fixture.anchor = TvUi.button(activity, "弹窗锚点", false, () -> { });
            fixture.button = TvUi.button(activity, "弹窗按钮", false,
                    () -> fixture.buttonClicks.incrementAndGet());
            page.addView(fixture.anchor, new LinearLayout.LayoutParams(dp(120), dp(56)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(140), dp(56));
            lp.setMargins(dp(16), 0, 0, 0);
            page.addView(fixture.button, lp);
            dialog = new AlertDialog.Builder(activity).setView(page).create();
            dialog.show();
            if (dialog.getWindow() != null) {
                dialog.getWindow().setLayout(dp(420), ViewGroup.LayoutParams.WRAP_CONTENT);
            }
            return null;
        });
        await("弹窗按钮没有完成布局", 5000, () -> fixture.button.getWidth() > 0
                && fixture.button.getRootView().hasWindowFocus());
        main(() -> {
            fixture.anchor.requestFocus();
            return null;
        });
        await("弹窗锚点未聚焦", 3000, fixture.anchor::isFocused);

        tapView(fixture.button);
        await("弹窗内未聚焦按钮首击未触发", 5000, () -> fixture.buttonClicks.get() == 1);
        assertTrue("弹窗按钮首击后未聚焦", main(fixture.button::isFocused));

        tapView(fixture.button);
        await("弹窗内已聚焦按钮未触发", 5000, () -> fixture.buttonClicks.get() == 2);
    }

    public void testSearchGoFirstTapUsesTouchBridge() throws Exception {
        activity = openActivity(SearchActivity.class, new Intent(
                getInstrumentation().getTargetContext(), SearchActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        await("搜索页没有就绪", 5000, activity::hasWindowFocus);
        final Button go = (Button) field(SearchActivity.class, "go");
        final EditText input = (EditText) field(SearchActivity.class, "input");
        await("搜索按钮没有完成布局", 5000, () -> go.getWidth() > 0);
        final AtomicInteger clicks = new AtomicInteger();
        main(() -> {
            input.requestFocus();
            go.setOnClickListener(v -> clicks.incrementAndGet());
            return null;
        });
        await("搜索输入框未聚焦", 3000, input::isFocused);
        assertFalse("搜索按钮不应预先聚焦", main(go::isFocused));

        tapView(go);
        await("搜索按钮首击未触发", 5000, () -> clicks.get() == 1);
        assertTrue("搜索按钮首击后未聚焦", main(go::isFocused));

        tapView(go);
        await("搜索按钮已聚焦后再点未触发", 5000, () -> clicks.get() == 2);
    }

    public void testAccountBackFirstTapClosesActivity() throws Exception {
        activity = openActivity(AccountActivity.class, new Intent(
                getInstrumentation().getTargetContext(), AccountActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        await("账号页没有就绪", 8000, () -> activity.hasWindowFocus()
                && findByTag(activity.getWindow().getDecorView(), "account-back") != null
                && findByTag(activity.getWindow().getDecorView(), "account-mode-sms") != null);
        final View back = main(() -> findByTag(
                activity.getWindow().getDecorView(), "account-back"));
        final View sms = main(() -> findByTag(
                activity.getWindow().getDecorView(), "account-mode-sms"));
        main(() -> {
            sms.requestFocus();
            return null;
        });
        await("账号页锚点未聚焦", 3000, sms::isFocused);
        assertFalse("返回按钮不应预先聚焦", main(back::isFocused));

        tapView(back);
        await("账号返回按钮首击未退出", 5000, () -> activity.isFinishing() || activity.isDestroyed());
    }

    public void testDpadWorksAfterTouchInTouchMode() throws Exception {
        openLibraryHost();
        Fixture fixture = installFixture();
        main(() -> {
            fixture.anchor.setNextFocusRightId(fixture.button.getId());
            fixture.button.setNextFocusLeftId(fixture.anchor.getId());
            fixture.button.setNextFocusRightId(fixture.button.getId());
            return null;
        });

        tapView(fixture.button);
        await("触摸首击后按钮未聚焦", 5000, fixture.button::isFocused);

        getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT);
        await("触摸后左方向键未回到锚点", 5000, fixture.anchor::isFocused);
        getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT);
        await("触摸后右方向键未回到目标按钮", 5000, fixture.button::isFocused);
        getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
        await("触摸后确认键未触发按钮", 5000, () -> fixture.buttonClicks.get() == 2);
    }

    public void testEditTextFirstTapKeepsFocusBehavior() throws Exception {
        openLibraryHost();
        Fixture fixture = installFixture();
        focusAnchor(fixture);

        tapView(fixture.edit);
        await("输入框首击未获得焦点", 5000, fixture.edit::isFocused);
        assertTrue("输入框仍应保持触摸模式", main(fixture.edit::isInTouchMode));
        assertEquals("输入框首击不应触发邻近按钮", 0, fixture.buttonClicks.get());
    }

    private void openLibraryHost() throws Exception {
        activity = openActivity(LibraryActivity.class,
                LibraryActivity.intent(getInstrumentation().getTargetContext(), false)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        await("本地页面宿主没有就绪", 8000, () -> activity.hasWindowFocus()
                && activity.getWindow().getDecorView().getWidth() > 0);
    }

    private Activity openActivity(Class<? extends Activity> type, Intent intent) {
        Activity opened = getInstrumentation().startActivitySync(intent);
        getInstrumentation().waitForIdleSync();
        assertTrue("启动的 Activity 类型不匹配", type.isInstance(opened));
        return opened;
    }

    private Fixture installFixture() throws Exception {
        final Fixture fixture = new Fixture();
        main(() -> {
            LinearLayout root = new LinearLayout(activity);
            root.setOrientation(LinearLayout.HORIZONTAL);
            root.setGravity(Gravity.CENTER);
            root.setBackgroundColor(TvUi.BG);
            root.setPadding(dp(40), dp(40), dp(40), dp(40));

            fixture.anchor = TvUi.button(activity, "锚点", false,
                    () -> fixture.anchorClicks.incrementAndGet());
            fixture.button = TvUi.button(activity, "目标按钮", false,
                    () -> fixture.buttonClicks.incrementAndGet());
            fixture.card = TvUi.column(activity);
            fixture.card.setId(View.generateViewId());
            fixture.card.setContentDescription("目标卡片");
            fixture.card.setPadding(dp(8), dp(8), dp(8), dp(8));
            TvFocus.applyCard(fixture.card, activity, 12);
            fixture.card.setOnClickListener(v -> fixture.cardClicks.incrementAndGet());
            fixture.cardChild = TvUi.heading(activity, "目标卡片", 18);
            ((TextView) fixture.cardChild).setGravity(Gravity.CENTER);
            fixture.card.addView(fixture.cardChild,
                    new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));

            fixture.edit = new EditText(activity);
            fixture.edit.setId(View.generateViewId());
            fixture.edit.setHint("输入框");
            fixture.edit.setInputType(InputType.TYPE_CLASS_TEXT);
            fixture.edit.setSingleLine(true);
            fixture.edit.setFocusable(true);
            fixture.edit.setFocusableInTouchMode(true);
            fixture.edit.setShowSoftInputOnFocus(false);

            root.addView(fixture.anchor, new LinearLayout.LayoutParams(dp(120), dp(64)));
            LinearLayout.LayoutParams buttonLp = new LinearLayout.LayoutParams(dp(140), dp(64));
            buttonLp.setMargins(dp(16), 0, 0, 0);
            root.addView(fixture.button, buttonLp);
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(dp(150), dp(96));
            cardLp.setMargins(dp(16), 0, 0, 0);
            root.addView(fixture.card, cardLp);
            LinearLayout.LayoutParams editLp = new LinearLayout.LayoutParams(dp(160), dp(64));
            editLp.setMargins(dp(16), 0, 0, 0);
            root.addView(fixture.edit, editLp);

            activity.setContentView(root);
            fixture.root = root;
            return null;
        });
        await("触控测试控件没有完成布局", 5000, () -> fixture.button.getWidth() > 0
                && fixture.card.getWidth() > 0 && fixture.edit.getWidth() > 0
                && fixture.button.getRootView().hasWindowFocus());
        focusAnchor(fixture);
        return fixture;
    }

    private void focusAnchor(Fixture fixture) throws Exception {
        main(() -> {
            fixture.anchor.requestFocus();
            return null;
        });
        await("锚点未能获得焦点", 3000, fixture.anchor::isFocused);
    }

    private void tapView(View view) throws Exception {
        int[] point = centerOnScreen(view);
        long down = SystemClock.uptimeMillis();
        inject(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN,
                point[0], point[1], 0));
        long up = Math.max(down + 16, SystemClock.uptimeMillis());
        inject(MotionEvent.obtain(down, up, MotionEvent.ACTION_UP,
                point[0], point[1], 0));
    }

    private void dragAcross(View view) throws Exception {
        int[] point = centerOnScreen(view);
        int slop = ViewConfiguration.get(activity).getScaledTouchSlop();
        long down = SystemClock.uptimeMillis();
        inject(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN,
                point[0], point[1], 0));
        for (int step = 1; step <= 3; step++) {
            inject(MotionEvent.obtain(down, SystemClock.uptimeMillis(),
                    MotionEvent.ACTION_MOVE, point[0] + slop * step, point[1], 0));
        }
        inject(MotionEvent.obtain(down, SystemClock.uptimeMillis(),
                MotionEvent.ACTION_UP, point[0] + slop * 3, point[1], 0));
    }

    private void injectSingleGesture(View view, boolean cancel) throws Exception {
        int[] point = centerOnScreen(view);
        long down = SystemClock.uptimeMillis();
        inject(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN,
                point[0], point[1], 0));
        inject(MotionEvent.obtain(down, Math.max(down + 16, SystemClock.uptimeMillis()),
                cancel ? MotionEvent.ACTION_CANCEL : MotionEvent.ACTION_UP,
                point[0], point[1], 0));
    }

    private void injectTwoPointerGesture(View view) throws Exception {
        int[] point = centerOnScreen(view);
        MotionEvent.PointerProperties[] properties = {
                new MotionEvent.PointerProperties(),
                new MotionEvent.PointerProperties()
        };
        properties[0].id = 0;
        properties[0].toolType = MotionEvent.TOOL_TYPE_FINGER;
        properties[1].id = 1;
        properties[1].toolType = MotionEvent.TOOL_TYPE_FINGER;
        MotionEvent.PointerCoords[] coords = {
                new MotionEvent.PointerCoords(),
                new MotionEvent.PointerCoords()
        };
        coords[0].setAxisValue(MotionEvent.AXIS_X, point[0]);
        coords[0].setAxisValue(MotionEvent.AXIS_Y, point[1]);
        coords[1].setAxisValue(MotionEvent.AXIS_X, point[0] + 12);
        coords[1].setAxisValue(MotionEvent.AXIS_Y, point[1]);

        long down = SystemClock.uptimeMillis();
        inject(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, 1,
                new MotionEvent.PointerProperties[]{properties[0]},
                new MotionEvent.PointerCoords[]{coords[0]},
                0, 0, 1, 1, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0));
        inject(MotionEvent.obtain(down, Math.max(down + 16, SystemClock.uptimeMillis()),
                MotionEvent.ACTION_POINTER_DOWN
                        | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                2, properties, coords,
                0, 0, 1, 1, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0));
        inject(MotionEvent.obtain(down, Math.max(down + 32, SystemClock.uptimeMillis()),
                MotionEvent.ACTION_POINTER_UP
                        | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                2, properties, coords,
                0, 0, 1, 1, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0));
        inject(MotionEvent.obtain(down, Math.max(down + 48, SystemClock.uptimeMillis()),
                MotionEvent.ACTION_UP, 1,
                new MotionEvent.PointerProperties[]{properties[0]},
                new MotionEvent.PointerCoords[]{coords[0]},
                0, 0, 1, 1, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0));
    }

    private void inject(MotionEvent event) {
        boolean accepted;
        try {
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            int displayId = activity == null ? 0
                    : activity.getWindow().getDecorView().getDisplay().getDisplayId();
            try {
                Method setDisplay = MotionEvent.class.getDeclaredMethod("setDisplayId", int.class);
                setDisplay.setAccessible(true);
                setDisplay.invoke(event, displayId);
            } catch (ReflectiveOperationException first) {
                try {
                    Field display = MotionEvent.class.getDeclaredField("mDisplayId");
                    display.setAccessible(true);
                    display.setInt(event, displayId);
                } catch (ReflectiveOperationException ignored) {
                    // Older test devices only have display 0, which is already the default.
                }
            }
            accepted = getInstrumentation().getUiAutomation().injectInputEvent(event, true);
        } finally {
            event.recycle();
        }
        assertTrue("UiAutomation 拒绝了触摸事件", accepted);
        getInstrumentation().waitForIdleSync();
    }

    private int[] centerOnScreen(View view) throws Exception {
        int[] out = main(() -> {
            Rect rect = new Rect();
            assertTrue("测试控件不可见", view.getGlobalVisibleRect(rect));
            int[] location = new int[2];
            view.getLocationOnScreen(location);
            return new int[]{
                    location[0] + view.getWidth() / 2,
                    location[1] + view.getHeight() / 2
            };
        });
        return out;
    }

    private View findByTag(View view, String tag) {
        if (tag.equals(view.getTag())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findByTag(group.getChildAt(i), tag);
                if (found != null) return found;
            }
        }
        return null;
    }

    private Object field(Class<?> owner, String name) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(activity);
    }

    private <T> T main(Supplier<T> task) {
        AtomicReference<T> value = new AtomicReference<>();
        getInstrumentation().runOnMainSync(() -> value.set(task.get()));
        return value.get();
    }

    private void await(String message, long timeout, Supplier<Boolean> condition) throws Exception {
        long deadline = SystemClock.uptimeMillis() + timeout;
        while (SystemClock.uptimeMillis() < deadline) {
            if (main(condition)) return;
            SystemClock.sleep(40);
        }
        fail(message);
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private static final class Fixture {
        LinearLayout root;
        TextView anchor;
        TextView button;
        LinearLayout card;
        View cardChild;
        EditText edit;
        final AtomicInteger anchorClicks = new AtomicInteger();
        final AtomicInteger buttonClicks = new AtomicInteger();
        final AtomicInteger cardClicks = new AtomicInteger();
    }
}
