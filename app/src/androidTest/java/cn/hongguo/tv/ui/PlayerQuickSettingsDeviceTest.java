package cn.hongguo.tv.ui;

import android.content.Intent;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import android.text.Layout;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.PixelCopy;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/** Actual remote dispatch and Views; a silent local decoder is the controlled media seam. */
public final class PlayerQuickSettingsDeviceTest extends InstrumentationTestCase {
    private static final String EPISODES = "[{\"vid\":\"quick-one\",\"num\":1},{\"vid\":\"quick-two\",\"num\":2},"
            + "{\"vid\":\"quick-three\",\"num\":3},{\"vid\":\"quick-four\",\"num\":4},{\"vid\":\"quick-five\",\"num\":5}]";
    private SeasonPlayerFixtureActivity activity;
    private SilentPlayer decoder;
    private int qualityBefore, speedBefore;
    private boolean autoplayBefore;

    @Override protected void setUp() throws Exception {
        super.setUp();
        QaAccountFixture.requireAnonymous(getInstrumentation().getTargetContext());
        activity = (SeasonPlayerFixtureActivity) getInstrumentation().startActivitySync(
                new Intent(getInstrumentation().getTargetContext(), SeasonPlayerFixtureActivity.class)
                        .putExtra(PlayerActivity.EXTRA_SERIES_ID, "9934444444444444444")
                        .putExtra(PlayerActivity.EXTRA_TITLE, "底部快捷设置离线验收")
                        .putExtra(PlayerActivity.EXTRA_COVER, "")
                        .putExtra(PlayerActivity.EXTRA_EPISODES, EPISODES)
                        .putExtra(PlayerActivity.EXTRA_START_INDEX, 0)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        waitFor("测试必须先进入无网络受控加载", () -> main(() -> ((TextView) field("status")).getText()
                .toString().contains("受控离线")), 8000);
        main(() -> {
            qualityBefore = activity.getPreferences(0).getInt("quality", 0);
            speedBefore = activity.getPreferences(0).getInt("speed", 0);
            autoplayBefore = activity.getPreferences(0).getBoolean("autoplay", true);
            decoder = new SilentPlayer();
            set("player", decoder); set("prepared", true); set("foreground", true);
            set("surfaceReady", false); set("userPaused", false); set("playbackWanted", true);
            set("capIndex", 0); set("speedIndex", 0); set("autoplay", true);
            return null;
        });
    }

    @Override protected void tearDown() throws Exception {
        try {
            if (activity != null) {
                main(() -> {
                    activity.getPreferences(0).edit().putInt("quality", qualityBefore)
                            .putInt("speed", speedBefore).putBoolean("autoplay", autoplayBefore).apply();
                    if (!activity.isFinishing() && !activity.isDestroyed()) activity.finish();
                    return null;
                });
                waitFor("测试播放器未销毁", () -> main(activity::isDestroyed), 5000);
            }
        } finally { super.tearDown(); }
    }

    public void testRemoteOpensCompactBottomControlsWithoutDialogOrPause() throws Exception {
        key(KeyEvent.KEYCODE_DPAD_UP);
        waitFor("上键未显示快捷清晰度控件", () -> main(() -> shown("player-quick:quality")), 2000);
        assertTrue("设置入口不能暂停视频", main(decoder::isPlaying));
        assertTrue("默认焦点应落到最常用清晰度", main(() -> view("player-quick:quality").hasFocus()));
        assertTrue("设置层仍使用独立大弹窗", main(activity::hasWindowFocus));
        assertTrue("播放器窗口不应压暗整个画面", main(() ->
                (activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_DIM_BEHIND) == 0));
        assertTrue("快捷设置应贴底且高度受限", main(() -> {
            View quick = (View) field("quickSettings"), root = activity.getWindow().getDecorView();
            int[] position = new int[2]; quick.getLocationOnScreen(position);
            return quick.getHeight() > 0 && quick.getHeight() < root.getHeight() * .42f
                    && position[1] >= root.getHeight() * .52f;
        }));
        for (String category : new String[]{"quality", "speed", "aspect", "autoplay", "episodes", "seasons", "favorite", "return"})
            assertTrue("快捷类别必须直接可见且可遥控", main(() -> shown("player-quick:" + category)
                    && view("player-quick:" + category).isFocusable()));
        captureRequestedFixture();
    }

    public void testDirectSpeedChoicePersistsWithoutReloadingOrChangingPauseIntent() throws Exception {
        key(KeyEvent.KEYCODE_DPAD_UP);
        waitFor("快捷条未就绪", () -> main(() -> shown("player-quick:speed")), 2000);
        key(KeyEvent.KEYCODE_DPAD_RIGHT); key(KeyEvent.KEYCODE_DPAD_CENTER);
        waitFor("倍速档位没有直接展示", () -> main(() -> shown("player-option:speed:0")), 2000);
        assertTrue("当前倍速必须有明确已选择状态", main(() -> view("player-option:speed:0").isSelected()));
        int generation = main(() -> (Integer) field("loadGeneration"));
        main(() -> { decoder.pause(); set("userPaused", true); set("playbackWanted", false); return null; });
        key(KeyEvent.KEYCODE_DPAD_RIGHT); key(KeyEvent.KEYCODE_DPAD_RIGHT); key(KeyEvent.KEYCODE_DPAD_CENTER);
        waitFor("倍速未应用选中的1.5倍", () -> main(() -> (Integer) field("speedIndex") == 2), 2000);
        assertEquals(2, (int) main(() -> activity.getPreferences(0).getInt("speed", -1)));
        assertEquals(1.5f, (float) main(() -> decoder.params.getSpeed()), .001f);
        assertSame("倍速不能创建另一个解码器", decoder, main(() -> field("player")));
        assertEquals("倍速不能重新取流", generation, (int) main(() -> (Integer) field("loadGeneration")));
        assertFalse("修改倍速不能把暂停变为播放", main(decoder::isPlaying));
        assertFalse("选择后应该收起设置回画面", main(() -> shown("player-quick:quality")));
    }

    public void testQualityTargetChoiceKeepsEpisodePositionAndPauseIntent() throws Exception {
        main(() -> { decoder.pause(); set("userPaused", true); set("playbackWanted", false);
            set("actualDefinition", "480p"); return null; });
        key(KeyEvent.KEYCODE_DPAD_UP); key(KeyEvent.KEYCODE_DPAD_CENTER);
        waitFor("清晰度需要直接显示3档", () -> main(() -> shown("player-option:quality:2")), 2000);
        assertTrue("当前目标上限不能被实际降档覆盖", main(() -> view("player-option:quality:0").isSelected()));
        assertTrue("实际画质与目标应有可读说明", main(() -> ((TextView) field("quickHint")).getText()
                .toString().contains("480p")));
        int before = main(() -> (Integer) field("loadGeneration"));
        key(KeyEvent.KEYCODE_DPAD_RIGHT); key(KeyEvent.KEYCODE_DPAD_CENTER);
        waitFor("目标清晰度未切换720p", () -> main(() -> (Integer) field("capIndex") == 1), 2000);
        assertEquals(1, (int) main(() -> activity.getPreferences(0).getInt("quality", -1)));
        assertEquals("不能切换到其他集", 0, (int) main(() -> (Integer) field("index")));
        assertEquals("位置必须传给替换片源", 4321L, (long) main(() -> (Long) field("requestedStartPosition")));
        assertEquals("仅重建一次本集请求", before + 1, (int) main(() -> (Integer) field("loadGeneration")));
        assertFalse(main(() -> (Boolean) field("playbackWanted")));
        assertTrue(main(() -> (Boolean) field("userPaused")));
        assertFalse(main(() -> shown("player-quick:quality")));
    }

    public void testCurrentQualityChoiceDoesNotReloadAndBackOnlyClosesSettings() throws Exception {
        key(KeyEvent.KEYCODE_MENU); key(KeyEvent.KEYCODE_DPAD_CENTER);
        waitFor("清晰度选项未就绪", () -> main(() -> shown("player-option:quality:0")), 2000);
        int before = main(() -> (Integer) field("loadGeneration"));
        key(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(before, (int) main(() -> (Integer) field("loadGeneration")));
        key(KeyEvent.KEYCODE_MENU); key(KeyEvent.KEYCODE_DPAD_CENTER);
        key(KeyEvent.KEYCODE_BACK);
        assertFalse(main(() -> shown("player-option:quality:0")));
        assertTrue("首个返回只回快捷条", main(() -> shown("player-quick:quality")));
        key(KeyEvent.KEYCODE_BACK);
        assertFalse(main(() -> shown("player-quick:quality")));
        assertFalse("关闭设置不能退出播放器", main(activity::isFinishing));
        assertTrue(main(decoder::isPlaying));
        key(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertEquals("设置关闭后恢复10秒快进", 1, (int) main(() -> decoder.seeks));
        key(KeyEvent.KEYCODE_DPAD_CENTER);
        assertFalse("设置关闭后确定键仍应暂停", main(decoder::isPlaying));
    }

    public void testFailedPreparationRemainsVisibleAfterClosingQuickSettings() throws Exception {
        main(() -> {
            // setUp reached the real fixture worker's terminal offline failure
            // before injecting its silent decoder. Restore that actual failed
            // preparation state; no transport or fabricated success is added.
            set("prepared", false);
            decoder.pause();
            set("userPaused", false);
            set("playbackWanted", true);
            return null;
        });
        assertTrue("测试必须保留真实受控失败文字", main(() -> ((TextView) field("status"))
                .getText().toString().contains("受控离线")));
        key(KeyEvent.KEYCODE_DPAD_UP);
        waitFor("失败状态仍需允许打开快捷设置", () -> main(() -> shown("player-quick:quality")), 2000);
        key(KeyEvent.KEYCODE_BACK);
        waitFor("返回没有关闭快捷设置", () -> main(() -> !shown("player-quick:quality")), 2000);
        assertTrue("失败提示不能留在透明控制层中", main(() -> {
            View overlay = (View) field("overlay");
            return overlay.isShown() && overlay.getAlpha() > .95f;
        }));
        assertTrue(main(() -> ((TextView) field("status")).getText().toString().contains("受控离线")));
        assertFalse("查看失败后返回不能退出播放器", main(activity::isFinishing));
    }

    public void testLargeFontAndNarrowQuickSettingsKeepLabelsAndRemoteAccess() throws Exception {
        key(KeyEvent.KEYCODE_DPAD_UP);
        waitFor("快捷条未就绪", () -> main(() -> shown("player-quick:quality")), 2000);
        int expectedWidth = main(() -> {
            Configuration enlarged = new Configuration(activity.getResources().getConfiguration());
            enlarged.fontScale = 2f;
            Context largeFont = activity.createConfigurationContext(enlarged);
            float textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12,
                    largeFont.getResources().getDisplayMetrics());
            ViewGroup categories = (ViewGroup) field("quickCategories");
            for (int i = 0; i < categories.getChildCount(); i++)
                ((TextView) categories.getChildAt(i)).setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize);
            // Use actual Android text measurement for a 2.0-font configuration
            // without changing global settings or another application's fonts.
            View quick = (View) field("quickSettings");
            int width = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 520,
                    activity.getResources().getDisplayMetrics()));
            ViewGroup.LayoutParams params = quick.getLayoutParams();
            params.width = width;
            quick.setLayoutParams(params);
            return width;
        });
        waitFor("窄宽重布局未完成", () -> main(() -> ((View) field("quickSettings")).getWidth() == expectedWidth
                && ((TextView) view("player-quick:quality")).getLayout() != null), 2000);
        String[] names = {"quality", "speed", "aspect", "autoplay", "episodes", "seasons", "favorite", "return"};
        for (String name : names) {
            assertTrue("大字或窄宽不得裁掉设置名称与当前档位", main(() -> labelFits((TextView) view("player-quick:" + name))));
        }
        for (int i = 0; i < names.length; i++) {
            if (i != 0) key(KeyEvent.KEYCODE_DPAD_RIGHT);
            final String tag = "player-quick:" + names[i];
            waitFor("遥控器不能到达窄宽中的设置项", () -> main(() -> {
                View selected = view(tag);
                Rect visible = new Rect();
                return selected.hasFocus() && selected.getGlobalVisibleRect(visible)
                        && visible.width() >= selected.getWidth() - 1;
            }), 2000);
        }
        key(KeyEvent.KEYCODE_DPAD_CENTER);
        assertFalse(main(() -> shown("player-quick:quality")));
        assertTrue("重新布局不能影响正常播放", main(decoder::isPlaying));
        assertFalse(main(activity::isFinishing));
    }

    public void testLargeFontAndNarrowSpeedOptionsKeepFullLabelsAndRemoteAccess() throws Exception {
        main(() -> { set("speedIndex", 1); return null; });
        key(KeyEvent.KEYCODE_DPAD_UP);
        waitFor("快捷条未就绪", () -> main(() -> shown("player-quick:speed")), 2000);
        key(KeyEvent.KEYCODE_DPAD_RIGHT);
        key(KeyEvent.KEYCODE_DPAD_CENTER);
        waitFor("倍速直接档位未显示", () -> main(() -> shown("player-option:speed:1")), 2000);
        assertEquals("1.25× · 已选", main(() -> ((TextView) view("player-option:speed:1")).getText().toString()));
        int generation = main(() -> (Integer) field("loadGeneration"));
        int expectedWidth = main(() -> {
            Configuration enlarged = new Configuration(activity.getResources().getConfiguration());
            enlarged.fontScale = 2f;
            Context largeFont = activity.createConfigurationContext(enlarged);
            float textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14,
                    largeFont.getResources().getDisplayMetrics());
            ViewGroup options = (ViewGroup) field("quickOptions");
            for (int i = 0; i < options.getChildCount(); i++)
                ((TextView) options.getChildAt(i)).setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize);
            View quick = (View) field("quickSettings");
            int width = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 520,
                    activity.getResources().getDisplayMetrics()));
            ViewGroup.LayoutParams params = quick.getLayoutParams();
            params.width = width;
            quick.setLayoutParams(params);
            return width;
        });
        waitFor("窄宽倍速选项重布局未完成", () -> main(() -> ((View) field("quickSettings")).getWidth() == expectedWidth
                && ((TextView) view("player-option:speed:1")).getLayout() != null), 2000);
        for (int i = 0; i < 4; i++) {
            final int choice = i;
            assertTrue("倍速数值、单位与已选标记必须完整显示在单行内", main(() -> {
                TextView option = (TextView) view("player-option:speed:" + choice);
                return labelFits(option) && option.getLayout().getLineCount() == 1;
            }));
        }
        key(KeyEvent.KEYCODE_DPAD_LEFT);
        for (int i = 0; i < 4; i++) {
            if (i != 0) key(KeyEvent.KEYCODE_DPAD_RIGHT);
            final String tag = "player-option:speed:" + i;
            waitFor("遥控器必须能把每个倍速完整滚进可见区域", () -> main(() -> {
                View selected = view(tag);
                Rect visible = new Rect();
                return selected.hasFocus() && selected.getGlobalVisibleRect(visible)
                        && visible.width() >= selected.getWidth() - 1;
            }), 2000);
        }
        assertEquals("选项布局不能重新取流", generation, (int) main(() -> (Integer) field("loadGeneration")));
        assertSame(decoder, main(() -> field("player")));
        key(KeyEvent.KEYCODE_BACK);
        assertTrue(main(() -> shown("player-quick:speed")));
        key(KeyEvent.KEYCODE_BACK);
        assertFalse(main(() -> shown("player-quick:quality")));
        assertTrue(main(decoder::isPlaying));
        assertFalse(main(activity::isFinishing));
    }

    private boolean labelFits(TextView view) {
        Layout layout = view.getLayout();
        if (layout == null || layout.getLineCount() == 0) return false;
        for (int line = 0; line < layout.getLineCount(); line++)
            if (layout.getEllipsisCount(line) != 0) return false;
        int last = layout.getLineCount() - 1;
        return layout.getLineEnd(last) >= view.getText().length()
                && layout.getLineBottom(last) <= view.getHeight() - view.getCompoundPaddingTop()
                        - view.getCompoundPaddingBottom();
    }

    private void key(int code) { getInstrumentation().sendKeyDownUpSync(code); }
    private void captureRequestedFixture() throws Exception {
        if (!(getInstrumentation() instanceof android.test.InstrumentationTestRunner)) return;
        android.os.Bundle arguments = ((android.test.InstrumentationTestRunner) getInstrumentation()).getArguments();
        if (arguments == null || !"true".equals(arguments.getString("capture_player_quick"))) return;
        assertTrue("可选截图需要Android26以上PixelCopy", android.os.Build.VERSION.SDK_INT >= 26);
        key(KeyEvent.KEYCODE_DPAD_CENTER);
        waitFor("截图前直接档位没有显示", () -> main(() -> shown("player-option:quality:0")), 2000);
        Thread.sleep(150);
        Bitmap bitmap = main(() -> Bitmap.createBitmap(activity.getWindow().getDecorView().getWidth(),
                activity.getWindow().getDecorView().getHeight(), Bitmap.Config.ARGB_8888));
        CountDownLatch copied = new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger code = new java.util.concurrent.atomic.AtomicInteger(-1);
        try {
            PixelCopy.request(activity.getWindow(), bitmap, result -> { code.set(result); copied.countDown(); },
                    new Handler(Looper.getMainLooper()));
            assertTrue("受控播放器截图超时", copied.await(5, TimeUnit.SECONDS));
            assertEquals("受控播放器截图失败", PixelCopy.SUCCESS, code.get());
            File directory = activity.getExternalFilesDir(null);
            assertNotNull("受控截图目录不可用", directory);
            // Fixed slot, explicitly requested, controlled silent decoder only.
            try (FileOutputStream output = new FileOutputStream(new File(directory, "player-quick.png"))) {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
            }
        } finally { bitmap.recycle(); }
    }
    private boolean shown(String tag) { View value = view(tag); return value != null && value.isShown(); }
    private View view(String tag) { return activity.getWindow().getDecorView().findViewWithTag(tag); }
    private void waitFor(String message, Supplier<Boolean> condition, long millis) throws Exception {
        long deadline = SystemClock.uptimeMillis() + millis;
        while (SystemClock.uptimeMillis() < deadline) { if (condition.get()) return; Thread.sleep(20); }
        assertTrue(message, condition.get());
    }
    private Object field(String name) {
        try { Field f = PlayerActivity.class.getDeclaredField(name); f.setAccessible(true); return f.get(activity); }
        catch (ReflectiveOperationException e) { throw new AssertionError("Missing player state: " + name); }
    }
    private void set(String name, Object value) {
        try { Field f = PlayerActivity.class.getDeclaredField(name); f.setAccessible(true); f.set(activity, value); }
        catch (ReflectiveOperationException e) { throw new AssertionError("Missing player state: " + name); }
    }
    private <T> T main(Supplier<T> action) {
        AtomicReference<T> value = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        assertTrue(new Handler(Looper.getMainLooper()).post(() -> {
            try { value.set(action.get()); } catch (Throwable error) { failure.set(error); }
            finally { done.countDown(); }
        }));
        try { assertTrue("Main-thread callback timed out", done.await(5, TimeUnit.SECONDS)); }
        catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new AssertionError(error); }
        if (failure.get() instanceof Error) throw (Error) failure.get();
        if (failure.get() instanceof RuntimeException) throw (RuntimeException) failure.get();
        if (failure.get() != null) throw new AssertionError("Main-thread callback failed");
        return value.get();
    }
    private static final class SilentPlayer extends MediaPlayer {
        boolean playing = true; int seeks;
        PlaybackParams params = new PlaybackParams().setSpeed(1);
        @Override public boolean isPlaying() { return playing; }
        @Override public int getCurrentPosition() { return 4321; }
        @Override public int getDuration() { return 60000; }
        @Override public void pause() { playing = false; }
        @Override public void start() { playing = true; }
        @Override public void seekTo(int target) { seeks++; }
        @Override public PlaybackParams getPlaybackParams() { return params; }
        @Override public void setPlaybackParams(PlaybackParams value) { params = value; }
    }
}
