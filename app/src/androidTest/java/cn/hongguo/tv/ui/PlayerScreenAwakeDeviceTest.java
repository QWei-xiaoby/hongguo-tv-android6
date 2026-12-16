package cn.hongguo.tv.ui;

import android.content.Intent;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Real window flags and lifecycle state with a controlled offline episode
 * worker. The silent MediaPlayer never starts native playback.
 */
public final class PlayerScreenAwakeDeviceTest extends InstrumentationTestCase {
    private static final String EPISODES = "[{\"vid\":\"awake-one\",\"num\":1},"
            + "{\"vid\":\"awake-two\",\"num\":2},{\"vid\":\"awake-three\",\"num\":3}]";

    private SeasonPlayerFixtureActivity activity;
    private SilentPlayer decoder;

    @Override protected void setUp() throws Exception {
        super.setUp();
        QaAccountFixture.requireAnonymous(getInstrumentation().getTargetContext());
        activity = (SeasonPlayerFixtureActivity) getInstrumentation().startActivitySync(
                new Intent(getInstrumentation().getTargetContext(), SeasonPlayerFixtureActivity.class)
                        .putExtra(PlayerActivity.EXTRA_SERIES_ID, "9936666666666666666")
                        .putExtra(PlayerActivity.EXTRA_TITLE, "播放常亮离线验收")
                        .putExtra(PlayerActivity.EXTRA_COVER, "")
                        .putExtra(PlayerActivity.EXTRA_EPISODES, EPISODES)
                        .putExtra(PlayerActivity.EXTRA_START_INDEX, 0)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        getInstrumentation().waitForIdleSync();
        waitFor("测试必须先进入受控离线加载", () -> status().contains("受控离线"), 8000);
        main(() -> {
            decoder = new SilentPlayer(false);
            set("player", decoder);
            set("prepared", true);
            set("surfaceReady", false);
            set("foreground", true);
            set("userPaused", true);
            set("playbackWanted", false);
            set("completedPosition", -1);
            set("activeEpisodeLoad", null);
            return null;
        });
    }

    @Override protected void tearDown() throws Exception {
        try {
            if (activity != null) {
                main(() -> {
                    if (!activity.isFinishing() && !activity.isDestroyed()) activity.finish();
                    return null;
                });
                waitFor("受控播放器未完成销毁", () -> main(activity::isDestroyed), 5000);
                assertFalse("退出播放器后仍保持常亮", keepScreenOn());
            }
        } finally {
            super.tearDown();
        }
    }

    public void testRemotePauseResumeTogglesWindowKeepScreenOn() throws Exception {
        assertFalse("仅打开尚未播放的播放器不应永久常亮", keepScreenOn());

        pressSelect();
        assertTrue("恢复播放后窗口未设置 FLAG_KEEP_SCREEN_ON", main(decoder::isPlaying));
        assertTrue("活跃播放必须阻止系统进入屏保", keepScreenOn());

        pressSelect();
        assertFalse("确定键暂停后播放器仍在播放", main(decoder::isPlaying));
        assertFalse("暂停后必须恢复系统默认屏保计时", keepScreenOn());

        pressSelect();
        assertTrue("再次继续播放没有恢复实际播放", main(decoder::isPlaying));
        assertTrue("继续播放后必须重新保持常亮", keepScreenOn());
    }

    public void testEpisodePreparationKeepsAwakeThenFailureClearsIt() throws Exception {
        pressSelect();
        assertTrue("前置活跃播放未设置常亮", keepScreenOn());
        assertTrue("播放准备前状态不是播放中", status().contains("播放中"));

        boolean awakeDuringLoad = main(() -> {
            try {
                Method play = PlayerActivity.class.getDeclaredMethod("play", int.class);
                play.setAccessible(true);
                play.invoke(activity, 1);
            } catch (ReflectiveOperationException error) {
                throw new AssertionError(error);
            }
            // Observe inside the same main-thread turn before the worker's
            // terminal failure callback can be posted back to the UI queue.
            return windowFlag();
        });
        assertTrue("切到下一集准备期间常亮中断", awakeDuringLoad);
        assertTrue("切集没有进入受控离线准备路径", main(() -> !decoder.isPlaying()));

        waitFor("受控取流失败未落到播放器", () -> status().contains("受控离线"), 5000);
        waitFor("取流失败后仍保持屏幕常亮", () -> !keepScreenOn(), 3000);
        assertFalse("失败后窗口仍带 FLAG_KEEP_SCREEN_ON", keepScreenOn());
    }

    public void testPauseBackgroundAndFinishClearWindowFlag() throws Exception {
        pressSelect();
        assertTrue("活跃播放尚未保持常亮", keepScreenOn());

        main(() -> {
            getInstrumentation().callActivityOnPause(activity);
            return null;
        });
        assertFalse("onPause 后仍保持常亮", keepScreenOn());
        assertFalse("离开前台时没有暂停解码器", main(decoder::isPlaying));

        main(() -> {
            getInstrumentation().callActivityOnResume(activity);
            return null;
        });
        assertFalse("回到已暂停的播放器时不应自动常亮", keepScreenOn());
        assertFalse("恢复页面不能擅自继续播放", main(decoder::isPlaying));

        pressSelect();
        assertTrue("重新开始播放未恢复常亮", keepScreenOn());
        main(() -> {
            activity.finish();
            return null;
        });
        waitFor("退出后页面没有完成销毁", () -> main(activity::isDestroyed), 5000);
        assertFalse("退出播放器后仍带 FLAG_KEEP_SCREEN_ON", keepScreenOn());
    }

    public void testPlaybackSessionTracksPlayPauseAndRelease() throws Exception {
        waitFor("初始暂停状态不应声明为活跃播放会话", () -> !playbackSessionActive(), 3000);
        pressSelect();
        waitFor("播放时没有发布活跃 MediaSession", this::playbackSessionActive, 3000);
        waitFor("播放时没有声明 PLAYING", () -> playbackSessionState() == 3, 3000);
        assertTrue("活跃播放没有持有媒体音频焦点", playbackSessionAudioFocus());

        pressSelect();
        waitFor("暂停后没有撤销 MediaSession 活跃状态", () -> !playbackSessionActive(), 3000);
        assertFalse("暂停后仍声明正在播放", playbackSessionState() == 3);
        assertFalse("暂停后没有释放媒体音频焦点", playbackSessionAudioFocus());

        pressSelect();
        waitFor("继续播放没有恢复 PLAYING 状态", () -> playbackSessionState() == 3, 3000);

        main(() -> {
            activity.finish();
            return null;
        });
        waitFor("退出后页面没有完成销毁", () -> main(activity::isDestroyed), 5000);
        assertFalse("退出播放器后 MediaSession 仍活跃", playbackSessionActive());
    }

    private void pressSelect() {
        main(() -> {
            long now = SystemClock.uptimeMillis();
            return activity.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, new KeyEvent(
                    now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0));
        });
    }

    private boolean keepScreenOn() {
        return main(this::windowFlag);
    }

    private boolean windowFlag() {
        return (activity.getWindow().getAttributes().flags
                & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0;
    }

    private boolean playbackSessionActive() {
        return main(() -> {
            Object session = field("playbackSession");
            if (session == null) return false;
            try {
                Method method = session.getClass().getDeclaredMethod("activeForTest");
                method.setAccessible(true);
                return (Boolean) method.invoke(session);
            } catch (ReflectiveOperationException error) {
                throw new AssertionError(error);
            }
        });
    }

    private int playbackSessionState() {
        return main(() -> {
            Object session = field("playbackSession");
            if (session == null) return -1;
            try {
                Method method = session.getClass().getDeclaredMethod("playbackStateForTest");
                method.setAccessible(true);
                return (Integer) method.invoke(session);
            } catch (ReflectiveOperationException error) {
                throw new AssertionError(error);
            }
        });
    }

    private boolean playbackSessionAudioFocus() {
        return main(() -> {
            Object session = field("playbackSession");
            if (session == null) return false;
            try {
                Method method = session.getClass().getDeclaredMethod("hasAudioFocusForTest");
                method.setAccessible(true);
                return (Boolean) method.invoke(session);
            } catch (ReflectiveOperationException error) {
                throw new AssertionError(error);
            }
        });
    }

    private String status() {
        return main(() -> ((TextView) field("status")).getText().toString());
    }

    private void waitFor(String message, Supplier<Boolean> condition, long millis) throws Exception {
        long deadline = SystemClock.uptimeMillis() + millis;
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition.get()) return;
            Thread.sleep(20);
        }
        assertTrue(message, condition.get());
    }

    private Object field(String name) {
        try {
            Field field = PlayerActivity.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(activity);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError("Missing player state: " + name, error);
        }
    }

    private void set(String name, Object value) {
        try {
            Field field = PlayerActivity.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(activity, value);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError("Missing player state: " + name, error);
        }
    }

    private <T> T main(Supplier<T> action) {
        AtomicReference<T> value = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        assertTrue(new Handler(Looper.getMainLooper()).post(() -> {
            try {
                value.set(action.get());
            } catch (Throwable error) {
                failure.set(error);
            } finally {
                done.countDown();
            }
        }));
        try {
            assertTrue("Main-thread callback timed out", done.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new AssertionError(error);
        }
        if (failure.get() instanceof Error) throw (Error) failure.get();
        if (failure.get() instanceof RuntimeException) throw (RuntimeException) failure.get();
        if (failure.get() != null) throw new AssertionError(failure.get());
        return value.get();
    }

    private static final class SilentPlayer extends MediaPlayer {
        private boolean playing;
        private PlaybackParams params = new PlaybackParams().setSpeed(1);

        SilentPlayer(boolean playing) {
            this.playing = playing;
        }

        @Override public boolean isPlaying() {
            return playing;
        }

        @Override public int getCurrentPosition() {
            return 4321;
        }

        @Override public int getDuration() {
            return 60000;
        }

        @Override public void pause() {
            playing = false;
        }

        @Override public void start() {
            playing = true;
        }

        @Override public void seekTo(int position) {
        }

        @Override public PlaybackParams getPlaybackParams() {
            return params;
        }

        @Override public void setPlaybackParams(PlaybackParams value) {
            params = value;
        }
    }
}
