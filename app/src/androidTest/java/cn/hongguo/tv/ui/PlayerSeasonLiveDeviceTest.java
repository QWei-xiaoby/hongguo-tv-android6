package cn.hongguo.tv.ui;

import android.content.Intent;
import android.app.Activity;
import android.app.Application;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.test.InstrumentationTestCase;
import android.view.KeyEvent;
import android.view.PixelCopy;
import android.view.SurfaceView;
import java.lang.reflect.Field;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import cn.hongguo.tv.api.Api;
import cn.hongguo.tv.cache.HistoryStore;
import cn.hongguo.tv.cache.SeasonRepository;
import cn.hongguo.tv.cache.WatchRecord;
import org.json.JSONArray;

/** Real .qa SurfaceView decoding: official season 1 episode 79 ends, season 2 episode 1 starts. */
public class PlayerSeasonLiveDeviceTest extends InstrumentationTestCase {
    private static final String SOURCE = "7481108346636864536", NEXT = "7577339455728520217";
    private PlayerActivity player;
    private Instrumentation.ActivityMonitor playerMonitor;
    private AudioManager audio;
    private int previousVolume;
    private boolean volumeCaptured;

    @Override protected void setUp() throws Exception {
        super.setUp();
        Context context = getInstrumentation().getTargetContext();
        QaAccountFixture.requireAnonymous(context);
        audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        assertNotNull("Media volume service unavailable", audio);
        previousVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
        volumeCaptured = true;
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0);
        playerMonitor = getInstrumentation().addMonitor(PlayerActivity.class.getName(), null, false);
    }

    private <T> T main(Supplier<T> action) {
        FutureTask<T> task = new FutureTask<>(action::get);
        getInstrumentation().runOnMainSync(task);
        try { return task.get(); }
        catch (Exception error) { throw new AssertionError("Season journey UI operation failed"); }
    }
    private Object field(String name) {
        try { Field field = PlayerActivity.class.getDeclaredField(name); field.setAccessible(true); return field.get(player); }
        catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }
    private void set(String name, Object value) {
        try { Field field = PlayerActivity.class.getDeclaredField(name); field.setAccessible(true); field.set(player,value); }
        catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }
    @Override protected void tearDown() throws Exception {
        try {
            if (player != null) QaAccountFixture.finish(getInstrumentation(), player);
            Activity last = playerMonitor == null ? null : playerMonitor.getLastActivity();
            if (last != null && last != player) QaAccountFixture.finish(getInstrumentation(), last);
            QaAccountFixture.requireAnonymous(getInstrumentation().getTargetContext());
        } finally {
            if (playerMonitor != null) getInstrumentation().removeMonitor(playerMonitor);
            if (volumeCaptured) audio.setStreamVolume(AudioManager.STREAM_MUSIC, previousVolume, 0);
            super.tearDown();
        }
    }

    private void report(String stage, boolean success, Bundle evidence) {
        Bundle fields = evidence == null ? new Bundle() : evidence;
        fields.putString("seasonStage", stage);
        fields.putBoolean("seasonSucceeded", success);
        getInstrumentation().sendStatus(2, fields);
    }

    public void testRealDecoderAutomaticallyContinuesFrom79ToNextSeason1() throws Exception {
        Api api = new Api(getInstrumentation().getTargetContext());
        SeasonRepository.Overview relation;
        JSONArray episodes;
        try {
            relation = new SeasonRepository(api).overview(SOURCE,true);
            episodes = Api.parseEpisodes(api.episodes(SOURCE),SOURCE);
        } catch (Exception error) {
            report("live-season-discovery", false, null);
            throw new AssertionError("Official season discovery or episode preflight did not complete");
        }
        Bundle discovery = new Bundle();
        discovery.putInt("verifiedSeasonCount", relation.items.size());
        discovery.putBoolean("discoveryComplete", relation.complete);
        discovery.putBoolean("suggestionDiscovery", "official-web-suggestion".equals(relation.discoverySource));
        discovery.putBoolean("expectedNextFound", relation.next != null && NEXT.equals(relation.next.series.seriesId));
        discovery.putInt("sourceEpisodeCount", episodes.length());
        report("live-season-discovery", discovery.getBoolean("expectedNextFound") && episodes.length() == 79, discovery);
        assertNotNull("官方下一季没有匹配",relation.next); assertEquals(NEXT,relation.next.series.seriesId);
        assertEquals(79,episodes.length()); assertEquals(79,episodes.getJSONObject(78).getInt("num"));
        Intent intent = PlayerActivity.intent(getInstrumentation().getTargetContext(),SOURCE,
                relation.current.series.title,relation.current.series.cover,episodes.toString())
                .putExtra(PlayerActivity.EXTRA_START_INDEX,78).putExtra("start_position_ms",0L)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        player = (PlayerActivity)getInstrumentation().startActivitySync(intent);
        main(() -> { set("autoplay",true); set("speedIndex",0); return null; });
        waitFor("第79集未真实解码",() -> playing(SOURCE),180000);
        observeSurface("source-last-episode-surface", SOURCE);
        waitFor("下一季首集未提前准备",() -> field("nextTarget") != null || playing(NEXT),180000);
        int from = main(() -> SOURCE.equals(field("seriesId"))
                ? ((MediaPlayer)field("player")).getCurrentPosition() : 200);
        main(() -> {
            if (SOURCE.equals(field("seriesId"))) {
                MediaPlayer decoder = (MediaPlayer)field("player");
                decoder.seekTo(Math.max(0,decoder.getDuration()-1200));
            }
            return null;
        });
        waitFor("季末未自动切到下一季真实解码",() -> playing(NEXT),120000);
        observeSurface("automatic-next-season-surface", NEXT);
        main(() -> {
            assertEquals(NEXT,field("seriesId")); assertEquals(0,field("index"));
            assertEquals(true,field("autoplay")); assertEquals(0,field("speedIndex"));
            assertNotNull(field("surface")); assertFalse(player.isFinishing());
            WatchRecord old = HistoryStore.get(getInstrumentation().getTargetContext()).find("local",SOURCE);
            assertNotNull(old); assertEquals(79,old.episode); assertTrue(old.position >= from);
            return null;
        });
        WatchRecord oldSeason = HistoryStore.get(getInstrumentation().getTargetContext()).find("local",SOURCE);
        long oldPosition = oldSeason.position;
        recreatePlayer();
        waitFor("播放器重建后没有恢复第二季真实解码",() -> playing(NEXT),90000);
        observeSurface("recreated-next-season-surface", NEXT);
        main(() -> {
            assertEquals(NEXT,field("seriesId")); assertEquals(0,field("index"));
            assertEquals(NEXT,player.getIntent().getStringExtra(PlayerActivity.EXTRA_SERIES_ID));
            assertTrue("Next-season title was not restored", relation.next.series.title.equals(field("seriesTitle")));
            assertTrue("Next-season cover was not restored", relation.next.series.cover.equals(field("seriesCover")));
            assertEquals(true,field("autoplay")); assertEquals(0,field("speedIndex"));
            WatchRecord source = HistoryStore.get(getInstrumentation().getTargetContext()).find("local",SOURCE);
            WatchRecord next = HistoryStore.get(getInstrumentation().getTargetContext()).find("local",NEXT);
            assertNotNull(source); assertNotNull(next); assertEquals(79,source.episode);
            assertEquals(oldPosition,source.position); assertEquals(1,next.episode);
            assertTrue(next.position > 0);
            return null;
        });
        getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP);
        main(() -> {
            AlertDialog menu = (AlertDialog)field("playbackMenu");
            assertNotNull(menu); assertTrue(menu.isShowing());
            assertEquals("全部季",menu.getListView().getAdapter().getItem(1));
            menu.getListView().requestFocus(); menu.getListView().setSelection(1);
            return null;
        });
        getInstrumentation().waitForIdleSync();
        getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
        waitFor("第二季全部季菜单没有加载",() -> field("seasonPicker") != null
                && ((AlertDialog)field("seasonPicker")).isShowing(),60000);
        Bundle restored = new Bundle();
        restored.putBoolean("sourceHistoryUnchangedAfterRecreate", true);
        restored.putBoolean("nextSeasonHistorySaved", true);
        restored.putBoolean("allSeasonsOpenedFromRemoteMenu", true);
        report("history-recreation-and-season-menu", true, restored);
    }

    private void recreatePlayer() throws Exception {
        PlayerActivity old = player;
        AtomicReference<PlayerActivity> replacement = new AtomicReference<>();
        CountDownLatch resumed = new CountDownLatch(1);
        Application application = (Application)getInstrumentation().getTargetContext().getApplicationContext();
        Application.ActivityLifecycleCallbacks callbacks = new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity activity, Bundle state) {
                if (activity instanceof PlayerActivity && activity != old) replacement.set((PlayerActivity)activity);
            }
            @Override public void onActivityResumed(Activity activity) {
                if (activity == replacement.get()) resumed.countDown();
            }
            @Override public void onActivityStarted(Activity activity) { }
            @Override public void onActivityPaused(Activity activity) { }
            @Override public void onActivityStopped(Activity activity) { }
            @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) { }
            @Override public void onActivityDestroyed(Activity activity) { }
        };
        main(() -> { application.registerActivityLifecycleCallbacks(callbacks); return null; });
        try {
            main(() -> { old.recreate(); return null; });
            assertTrue("重建没有产生新播放器Activity",resumed.await(15,TimeUnit.SECONDS));
            player = replacement.get(); assertNotNull(player);
        } finally {
            if (replacement.get() != null) player = replacement.get();
            main(() -> { application.unregisterActivityLifecycleCallbacks(callbacks); return null; });
        }
    }

    private boolean playing(String series) {
        try {
            MediaPlayer decoder = (MediaPlayer)field("player");
            SurfaceView surface = (SurfaceView)field("surface");
            return !player.isFinishing() && !player.isDestroyed() && (Boolean)field("foreground")
                    && series.equals(field("seriesId")) && (Boolean)field("prepared") && decoder != null
                    && surface != null && surface.isShown() && surface.getHolder().getSurface().isValid()
                    && decoder.isPlaying() && decoder.getVideoWidth()>0 && decoder.getCurrentPosition()>200;
        } catch (IllegalStateException error) { return false; }
    }

    private Bitmap copySurface() throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
        CountDownLatch done = new CountDownLatch(1);
        AtomicInteger result = new AtomicInteger(-1);
        try {
            main(() -> {
                PixelCopy.request((SurfaceView)field("surface"), bitmap,
                        code -> { result.set(code); done.countDown(); }, new Handler(Looper.getMainLooper()));
                return null;
            });
            assertTrue("Season surface sample did not complete", done.await(3, TimeUnit.SECONDS));
            assertEquals("Season surface sample failed", PixelCopy.SUCCESS, result.get());
            return bitmap;
        } catch (Exception | AssertionError error) { bitmap.recycle(); throw error; }
    }

    private void observeSurface(String stage, String series) throws Exception {
        MediaPlayer decoder = main(() -> (MediaPlayer)field("player"));
        int initialPosition = main(decoder::getCurrentPosition);
        long start = SystemClock.elapsedRealtime();
        Bitmap previous = null;
        int copies = 0, changedPairs = 0, visibleSamples = 0;
        try {
            while (SystemClock.elapsedRealtime() - start < 8000) {
                assertTrue("Season target changed during sampling", main(() -> field("player") == decoder && playing(series)));
                Bitmap next = copySurface(); copies++;
                int bright = 0, changed = 0, energy = 0;
                try {
                    for (int y = 0; y < next.getHeight(); y += 2) for (int x = 0; x < next.getWidth(); x += 2) {
                        int b = next.getPixel(x,y);
                        if ((b >>> 16 & 255) > 12 || (b >>> 8 & 255) > 12 || (b & 255) > 12) bright++;
                        if (previous != null) {
                            int a = previous.getPixel(x,y);
                            int delta = Math.abs((a >>> 16 & 255) - (b >>> 16 & 255))
                                    + Math.abs((a >>> 8 & 255) - (b >>> 8 & 255)) + Math.abs((a & 255) - (b & 255));
                            if (delta > 12) { changed++; energy += delta; }
                        }
                    }
                } finally { if (previous != null) previous.recycle(); previous = next; }
                if (bright >= 64) visibleSamples++;
                if (changed >= 8 && energy >= 512) changedPairs++;
                int advanced = main(decoder::getCurrentPosition) - initialPosition;
                if (SystemClock.elapsedRealtime() - start >= 1500 && advanced >= 1000
                        && changedPairs > 0 && visibleSamples > 0) break;
                Thread.sleep(350);
            }
            int advanced = main(decoder::getCurrentPosition) - initialPosition;
            boolean success = advanced >= 1000 && changedPairs > 0 && visibleSamples > 0;
            Bundle evidence = new Bundle();
            evidence.putInt("surfaceCopies", copies);
            evidence.putInt("changedSurfacePairs", changedPairs);
            evidence.putBoolean("surfaceNonBlank", visibleSamples > 0);
            evidence.putInt("positionAdvanceMillis", advanced);
            evidence.putLong("observationMillis", SystemClock.elapsedRealtime() - start);
            evidence.putInt("decodedWidth", main(decoder::getVideoWidth));
            evidence.putInt("decodedHeight", main(decoder::getVideoHeight));
            report(stage, success, evidence);
            assertTrue("Season playback did not show changing pixels and an advancing media clock", success);
        } finally { if (previous != null) previous.recycle(); }
    }

    private void waitFor(String message, Supplier<Boolean> condition, long timeout) throws Exception {
        long deadline = SystemClock.elapsedRealtime()+timeout;
        while(SystemClock.elapsedRealtime()<deadline) {
            if(main(condition)) return;
            Thread.sleep(100);
        }
        report("player-wait-timeout", false, null);
        fail(message + main(() -> {
            SeasonRepository.Overview overview=(SeasonRepository.Overview)field("seasonOverview");
            return " [foreground="+field("foreground")+",index="+field("index")+",prepared="+field("prepared")
                    +",busy="+field("overviewBusy")+",requested="+field("showSeasonsWhenReady")
                    +",overviewErrorPresent="+(field("overviewError")!=null)+",seasons="+(overview==null?-1:overview.items.size())+"]";
        }));
    }
}
