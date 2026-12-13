package cn.hongguo.tv.media;

import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.test.InstrumentationTestCase;
import cn.hongguo.tv.cache.MediaCache;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.URI;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONObject;

/** Real preparation/cache paths and a real decoder; all files and HTTP are isolated QA fixtures. */
public final class EpisodeIntegrityDeviceTest extends InstrumentationTestCase {
    private File directory;
    private MediaCache cache;
    private ServerSocket listener;
    private final Set<Socket> sockets = ConcurrentHashMap.newKeySet();
    private final ExecutorService workers = Executors.newCachedThreadPool();
    private final AtomicInteger validRequests = new AtomicInteger(), invalidRequests = new AtomicInteger();
    private volatile boolean closed;
    private byte[] media;
    private SyntheticCencFixture cenc;
    private ProxySelector previousProxy;
    private static final byte[] INVALID = "<html><body>temporary CDN error</body></html>".getBytes(java.nio.charset.StandardCharsets.UTF_8);

    @Override protected void setUp() throws Exception {
        super.setUp();
        Context target = getInstrumentation().getTargetContext();
        assertTrue(target.getPackageName().endsWith(".qa"));
        directory = new File(target.getCacheDir(), "episode-integrity-test");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        cache = new MediaCache(new ContextWrapper(target) {
            @Override public File getCacheDir() { return directory; }
        });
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
        try (InputStream in = getInstrumentation().getContext().getAssets().open("prefetch-fixture.mp4")) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] block = new byte[8192]; int count;
            while ((count = in.read(block)) != -1) bytes.write(block, 0, count);
            media = bytes.toByteArray();
        }
        cenc = new SyntheticCencFixture(media);
        listener = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));
        Thread accept = new Thread(() -> {
            while (!closed) {
                try {
                    Socket socket = listener.accept(); sockets.add(socket);
                    workers.execute(() -> serve(socket));
                } catch (Exception ignored) { if (!closed) throw new AssertionError("Local media fixture stopped"); }
            }
        }, "integrity-fixture-listener");
        accept.setDaemon(true); accept.start();
    }

    @Override protected void tearDown() throws Exception {
        try {
            closed = true;
            if (listener != null) listener.close();
            for (Socket socket : sockets) try { socket.close(); } catch (IOException ignored) { }
            workers.shutdownNow(); workers.awaitTermination(2, TimeUnit.SECONDS);
            eraseFixture(directory);
            ProxySelector.setDefault(previousProxy);
        } finally { super.tearDown(); }
    }

    private static void eraseFixture(File file) {
        if (file == null) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) eraseFixture(child);
        file.delete();
    }
    private String url(String path) { return "http://127.0.0.1:" + listener.getLocalPort() + path; }

    private void serve(Socket socket) {
        try (Socket connection = socket) {
            connection.setSoTimeout(10000);
            BufferedReader input = new BufferedReader(new InputStreamReader(connection.getInputStream(), "US-ASCII"));
            String request = input.readLine(); if (request == null) return;
            String path = request.split(" ")[1];
            String header; while ((header = input.readLine()) != null && !header.isEmpty()) { }
            boolean bad = path.startsWith("/invalid.mp4");
            if (bad) invalidRequests.incrementAndGet(); else validRequests.incrementAndGet();
            byte[] bytes = bad ? INVALID : "/encrypted.mp4".equals(path) ? cenc.encrypted : media;
            OutputStream output = connection.getOutputStream();
            output.write(("HTTP/1.1 200 OK\r\nContent-Type: " + (bad ? "text/html" : "video/mp4")
                    + "\r\nContent-Length: " + bytes.length + "\r\nConnection: close\r\n\r\n").getBytes("US-ASCII"));
            output.write(bytes); output.flush();
        } catch (Exception ignored) { } finally { sockets.remove(socket); }
    }

    private static final class Outcome implements EpisodePreparer.Listener {
        File ready;
        String error;
        @Override public void onProgress(String stage, int pct) { }
        @Override public void onDone(File file) { ready = file; }
        @Override public void onError(String message) { error = message; }
    }

    private static void assertDecodes(File file) throws Exception {
        assertNotNull("No completed media file", file);
        MediaMetadataRetriever decoder = new MediaMetadataRetriever();
        try {
            decoder.setDataSource(file.getAbsolutePath());
            Bitmap bitmap = decoder.getFrameAtTime(1000000L);
            assertNotNull("Prepared bytes do not decode to a video frame", bitmap);
            bitmap.recycle();
        } finally { decoder.release(); }
    }

    public void testCorruptExistingCacheIsReplacedWithRealVideo() throws Exception {
        String vid = "qa-corrupt-cache", definition = "fixture";
        try (OutputStream out = new FileOutputStream(cache.plainFile(vid, definition))) { out.write(INVALID); }
        Outcome outcome = new Outcome();
        new EpisodePreparer(cache).prepare(vid, definition, url("/valid.mp4"), "", false, outcome);
        assertNull(outcome.error);
        assertEquals("Retry reused corrupt cached bytes instead of requesting a valid source", 1, validRequests.get());
        assertDecodes(outcome.ready);
    }

    public void testHttp200ErrorPageFallsThroughToBackupVideo() throws Exception {
        String main = url("/invalid.mp4"), backup = url("/valid.mp4");
        JSONObject raw = new JSONObject().put("main_url", main).put("backup_url", backup);
        TrackPicker.Track track = new TrackPicker.Track(raw, "fixture", "h264", 160, 90, media.length,
                main, backup, "", false);
        Outcome outcome = new Outcome();
        new EpisodePreparer(cache).prepare("qa-bad-primary", track, new PreparationCancellation(), outcome);
        assertNull(outcome.error);
        assertEquals(1, invalidRequests.get());
        assertEquals("An HTTP 200 error page prevented the valid backup from being tried", 1, validRequests.get());
        assertDecodes(outcome.ready);
    }

    public void testEncryptedHttp200ErrorPageFallsThroughToDecodableBackup() throws Exception {
        String main = url("/invalid.mp4"), backup = url("/encrypted.mp4");
        JSONObject raw = new JSONObject().put("main_url", main).put("backup_url", backup);
        TrackPicker.Track track = new TrackPicker.Track(raw, "encrypted-fixture", "h264", 160, 90, cenc.encrypted.length,
                main, backup, cenc.spade, true);
        Outcome outcome = new Outcome();
        new EpisodePreparer(cache).prepare("qa-cenc-bad-primary", track, new PreparationCancellation(), outcome);
        assertEquals(1, invalidRequests.get());
        assertEquals("Encrypted primary error body prevented the valid CDN backup", 1, validRequests.get());
        assertNull("Valid encrypted backup failed preparation", outcome.error);
        assertDecodes(outcome.ready);
        assertFalse(cache.cipherFile("qa-cenc-bad-primary", "encrypted-fixture").exists());
        assertFalse(new File(cache.plainFile("qa-cenc-bad-primary", "encrypted-fixture").getPath() + ".part").exists());
    }

    public void testAllEncryptedErrorPagesFailWithoutPublishingMedia() throws Exception {
        String main = url("/invalid.mp4"), backup = url("/invalid.mp4?backup");
        JSONObject raw = new JSONObject().put("main_url", main).put("backup_url", backup);
        TrackPicker.Track track = new TrackPicker.Track(raw, "encrypted-invalid", "h264", 160, 90, cenc.encrypted.length,
                main, backup, cenc.spade, true);
        Outcome outcome = new Outcome();
        new EpisodePreparer(cache).prepare("qa-cenc-all-invalid", track, new PreparationCancellation(), outcome);
        assertEquals("Every encrypted CDN route must be considered before reporting failure", 2, invalidRequests.get());
        assertNull(outcome.ready);
        assertNotNull(outcome.error);
        assertFalse(cache.plainFile("qa-cenc-all-invalid", "encrypted-invalid").exists());
        assertFalse(cache.cipherFile("qa-cenc-all-invalid", "encrypted-invalid").exists());
        assertFalse(new File(cache.plainFile("qa-cenc-all-invalid", "encrypted-invalid").getPath() + ".part").exists());
    }
}
