package cn.hongguo.tv.ui;

import android.content.Intent;
import android.test.InstrumentationTestCase;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.URI;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import cn.hongguo.tv.account.Account;
import cn.hongguo.tv.api.Api;
import cn.hongguo.tv.cache.MediaCache;
import cn.hongguo.tv.cache.SeasonRepository;

/** Runs the production season selection, compatibility resolution, refresh and file preparation. */
public class SeasonTrackFallbackDeviceTest extends InstrumentationTestCase {
    private static final String SOURCE = "9900000000000000101", TARGET = "9900000000000000102";
    private SeasonTrackFixtureActivity player;
    private ServerSocket server;
    private byte[] media;
    private String vid;
    private volatile boolean stopped;
    private ProxySelector previousProxy;
    private final AtomicInteger readyDownloads = new AtomicInteger(), expiredDownloads = new AtomicInteger();

    @Override protected void setUp() throws Exception {
        super.setUp();
        assertTrue(getInstrumentation().getTargetContext().getPackageName().endsWith(".qa"));
        assertFalse("Existing accounts are never cleared", Account.load(getInstrumentation().getTargetContext()).loggedIn());
        previousProxy = ProxySelector.getDefault();
        ProxySelector.setDefault(new ProxySelector() {
            @Override public List<Proxy> select(URI uri) {
                return "127.0.0.1".equals(uri.getHost()) || previousProxy == null
                        ? Collections.singletonList(Proxy.NO_PROXY) : previousProxy.select(uri);
            }
            @Override public void connectFailed(URI uri, SocketAddress address, IOException error) {
                if (previousProxy != null) previousProxy.connectFailed(uri, address, error);
            }
        });
        vid = "qa-season-track-" + (getName().hashCode() & 0x7fffffff);
        for (String definition : new String[]{"720p", "480p"}) {
            File cached = new MediaCache(getInstrumentation().getTargetContext()).plainFile(vid, definition);
            if (cached.exists()) assertTrue(cached.delete());
        }
        try (InputStream in = getInstrumentation().getContext().getAssets().open("prefetch-fixture.mp4")) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(); byte[] block = new byte[8192]; int count;
            while ((count = in.read(block)) != -1) bytes.write(block, 0, count);
            media = bytes.toByteArray();
        }
        server = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
        new Thread(() -> {
            while (!stopped) {
                try { Socket connection = server.accept(); new Thread(() -> serve(connection), "season-track-http").start(); }
                catch (IOException error) { break; }
            }
        }, "season-track-server").start();
    }

    private void serve(Socket socket) {
        try (Socket connection = socket) {
            BufferedReader input = new BufferedReader(new InputStreamReader(connection.getInputStream(), "US-ASCII"));
            String request = input.readLine(); if (request == null) return;
            String path = request.split(" ")[1], line;
            while ((line = input.readLine()) != null && !line.isEmpty()) { }
            OutputStream out = connection.getOutputStream();
            if ("/expired.mp4".equals(path)) {
                expiredDownloads.incrementAndGet();
                out.write("HTTP/1.1 503 Unavailable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes("US-ASCII"));
            } else if ("/ready.mp4".equals(path)) {
                readyDownloads.incrementAndGet();
                out.write(("HTTP/1.1 200 OK\r\nContent-Type: video/mp4\r\nContent-Length: " + media.length
                        + "\r\nConnection: close\r\n\r\n").getBytes("US-ASCII"));
                out.write(media);
            } else out.write("HTTP/1.1 404 Missing\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes("US-ASCII"));
            out.flush();
        } catch (IOException ignored) { }
    }

    @Override protected void tearDown() throws Exception {
        try {
            if (player != null) { main(() -> { player.finish(); return null; }); await(player::isDestroyed, 5000); }
            stopped = true; if (server != null) server.close();
        } finally { ProxySelector.setDefault(previousProxy); super.tearDown(); }
    }

    private <T> T main(Supplier<T> action) {
        AtomicReference<T> value = new AtomicReference<>(); AtomicReference<Throwable> error = new AtomicReference<>();
        getInstrumentation().runOnMainSync(() -> { try { value.set(action.get()); } catch (Throwable failure) { error.set(failure); } });
        if (error.get() != null) throw new AssertionError(error.get());
        return value.get();
    }
    private Object field(String name) {
        try { Field value = PlayerActivity.class.getDeclaredField(name); value.setAccessible(true); return value.get(player); }
        catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }
    private void set(String name, Object value) {
        try { Field target = PlayerActivity.class.getDeclaredField(name); target.setAccessible(true); target.set(player, value); }
        catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }
    private void await(Supplier<Boolean> condition, long timeout) throws Exception {
        long end = android.os.SystemClock.uptimeMillis() + timeout;
        while (android.os.SystemClock.uptimeMillis() < end) { if (main(condition)) return; Thread.sleep(20); }
        assertTrue("Season path did not finish: " + main(() -> String.valueOf(field("playbackStatusProbe"))), main(condition));
    }
    private void open(boolean refresh) throws Exception {
        Intent intent = new Intent(getInstrumentation().getTargetContext(), SeasonTrackFixtureActivity.class)
                .putExtra(PlayerActivity.EXTRA_SERIES_ID, SOURCE).putExtra(PlayerActivity.EXTRA_TITLE, "离线第一季")
                .putExtra(PlayerActivity.EXTRA_EPISODES, "[{\"vid\":\"fixture-source\",\"num\":1}]")
                .putExtra(PlayerActivity.EXTRA_START_INDEX, 0).putExtra("fixture_vid", vid)
                .putExtra("fixture_origin", "http://127.0.0.1:" + server.getLocalPort())
                .putExtra("fixture_bytes", (long) media.length).putExtra("fixture_refresh", refresh)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        player = (SeasonTrackFixtureActivity) getInstrumentation().startActivitySync(intent);
        await(() -> (Boolean) field("foreground") && String.valueOf(field("playbackStatusProbe")).contains("受控离线"), 10000);
        main(() -> { set("surfaceReady", false); return null; });
    }
    private void selectTargetSeason() {
        main(() -> {
            try {
                Api.Series series = new Api.Series(); series.seriesId = TARGET; series.title = "离线第二季"; series.episodeCount = 1;
                Constructor<SeasonRepository.Season> constructor = SeasonRepository.Season.class
                        .getDeclaredConstructor(int.class, Api.Series.class, int.class);
                constructor.setAccessible(true);
                Method select = PlayerActivity.class.getDeclaredMethod("selectSeason", SeasonRepository.Season.class);
                select.setAccessible(true); select.invoke(player, constructor.newInstance(2, series, 1));
            } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
            return null;
        });
    }
    private void awaitTarget() throws Exception {
        await(() -> TARGET.equals(field("seriesId")) || !String.valueOf(field("nextError")).isEmpty(), 10000);
        assertEquals("Cross-season playback must resolve a compatible track", TARGET, main(() -> field("seriesId")));
        assertNotNull("A compatible file must reach the actual playback handoff", main(() -> field("pendingFile")));
        assertEquals(media.length, ((File) main(() -> field("pendingFile"))).length());
    }

    public void testSeasonStartFallsBackWhenDefaultTracksAreUndecodable() throws Exception {
        open(false); selectTargetSeason(); awaitTarget();
        assertEquals(1, player.modelRequests.get()); assertEquals(1, player.compatibleRequests.get());
        assertEquals(1, readyDownloads.get()); assertEquals(0, expiredDownloads.get());
    }

    public void testSeasonRefreshFallsBackAgainWhenFreshDefaultTracksAreUndecodable() throws Exception {
        open(true); selectTargetSeason(); awaitTarget();
        assertEquals(2, player.modelRequests.get()); assertEquals(2, player.compatibleRequests.get());
        assertEquals(1, expiredDownloads.get()); assertEquals(1, readyDownloads.get());
        assertEquals("The quality label must describe the refreshed file", "480p", main(() -> field("actualDefinition")));
    }
}
