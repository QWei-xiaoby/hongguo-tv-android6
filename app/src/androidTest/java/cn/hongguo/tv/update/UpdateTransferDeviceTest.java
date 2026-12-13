package cn.hongguo.tv.update;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.test.InstrumentationTestCase;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.json.JSONObject;

/** Full production download/check/cache/provider paths with bounded local HTTP fixtures.
 * No installer is launched, no public mirror is contacted and no account data is changed.
 * Run instrumentation serially: each test restores the mirror arrays in its finally block.
 */
public final class UpdateTransferDeviceTest extends InstrumentationTestCase {
    private File workspace;
    private Context isolated;
    private LocalServer server;
    private final byte[] payload = new byte[32768];

    @Override protected void setUp() throws Exception {
        super.setUp();
        Context target = getInstrumentation().getTargetContext();
        assertTrue(target.getPackageName().endsWith(".qa"));
        workspace = new File(target.getCacheDir(), "update-transfer-test");
        assertTrue(workspace.isDirectory() || workspace.mkdirs());
        isolated = new ContextWrapper(target) {
            @Override public File getCacheDir() { return workspace; }
        };
        for (int i = 0; i < payload.length; i++) payload[i] = (byte) (i * 37 + 11);
        server = new LocalServer();
    }

    @Override protected void tearDown() throws Exception {
        try {
            if (server != null) server.close();
            eraseFixture(workspace);
        } finally { super.tearDown(); }
    }

    private static void eraseFixture(File file) {
        if (file == null) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) eraseFixture(child);
        file.delete();
    }

    private static void write(File file, byte[] bytes) throws Exception {
        try (OutputStream out = new FileOutputStream(file)) { out.write(bytes); }
    }

    private static String digest(byte[] bytes) throws Exception {
        StringBuilder text = new StringBuilder();
        for (byte value : MessageDigest.getInstance("SHA-256").digest(bytes)) {
            text.append(String.format("%02x", value & 255));
        }
        return text.toString();
    }

    private static String[] array(Class<?> owner, String name) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return (String[]) field.get(null);
    }

    private static final class Outcome implements ApkInstaller.Progress {
        int successes, failures, lastProgress = -1;
        long completedBytes;
        File result;
        @Override public void onProgress(int pct, long doneBytes, long totalBytes) {
            assertTrue(pct >= 0 && pct <= 100);
            assertTrue(doneBytes <= totalBytes);
            lastProgress = pct;
            completedBytes = doneBytes;
        }
        @Override public void onError(String message) { failures++; }
        @Override public void onDone(File apk) { successes++; result = apk; }
    }

    private Outcome download(String path, String hash, long size, File destination) throws Exception {
        String[] proxies = array(ApkInstaller.class, "PROXIES");
        String[] previous = proxies.clone();
        try {
            Arrays.fill(proxies, "");
            Outcome outcome = new Outcome();
            ApkInstaller.download(server.url(path), hash, size, destination, outcome);
            return outcome;
        } finally { System.arraycopy(previous, 0, proxies, 0, previous.length); }
    }

    private File destination() { return new File(workspace, "result.apk"); }

    private void assertUnpublished(Outcome outcome, File file) {
        assertEquals(0, outcome.successes);
        assertEquals(1, outcome.failures);
        assertFalse(file.exists());
        assertFalse(new File(file.getPath() + ".part").exists());
    }

    public void testVerifiedDownloadPublishesOnlyCompleteFile() throws Exception {
        Route route = server.add("/valid", (attempt) -> Reply.ok(payload));
        File dst = destination();
        Outcome outcome = download("/valid", digest(payload), payload.length, dst);
        assertEquals(1, outcome.successes);
        assertEquals(0, outcome.failures);
        assertEquals(dst, outcome.result);
        assertEquals(payload.length, dst.length());
        assertEquals(digest(payload), ApkInstaller.sha256(dst));
        assertEquals(100, outcome.lastProgress);
        assertEquals(payload.length, outcome.completedBytes);
        assertEquals(1, route.requests.get());
        assertFalse(new File(dst.getPath() + ".part").exists());
    }

    public void testReleaseRedirectReachesVerifiedPayload() throws Exception {
        Route redirect = server.add("/redirect", (attempt) -> Reply.redirect(server.url("/payload")));
        Route bytes = server.add("/payload", (attempt) -> Reply.ok(payload));
        Outcome outcome = download("/redirect", digest(payload), payload.length, destination());
        assertEquals(1, outcome.successes);
        assertEquals(1, redirect.requests.get());
        assertEquals(1, bytes.requests.get());
        assertEquals(digest(payload), ApkInstaller.sha256(outcome.result));
    }

    public void testCorruptMirrorFallsThroughToNextVerifiedAttempt() throws Exception {
        byte[] corrupt = payload.clone(); corrupt[0] ^= 1;
        Route route = server.add("/recover", (attempt) -> Reply.ok(attempt == 1 ? corrupt : payload));
        Outcome outcome = download("/recover", digest(payload), payload.length, destination());
        assertEquals(1, outcome.successes);
        assertEquals(0, outcome.failures);
        assertEquals(2, route.requests.get());
        assertEquals(digest(payload), ApkInstaller.sha256(outcome.result));
    }

    public void testHashMismatchNeverPublishesAndCleansPartialFile() throws Exception {
        Route route = server.add("/wrong-hash", (attempt) -> Reply.ok(payload));
        File dst = destination();
        Outcome outcome = download("/wrong-hash", digest(new byte[]{1}), payload.length, dst);
        assertUnpublished(outcome, dst);
        assertEquals(5, route.requests.get());
    }

    public void testTruncatedTransferNeverPublishesAndCleansPartialFile() throws Exception {
        Route route = server.add("/truncated", (attempt) -> new Reply(200, payload.length,
                Arrays.copyOf(payload, payload.length / 2), ""));
        File dst = destination();
        assertUnpublished(download("/truncated", digest(payload), payload.length, dst), dst);
        assertEquals(5, route.requests.get());
    }

    public void testOversizedTransferNeverPublishesAndCleansPartialFile() throws Exception {
        Route route = server.add("/oversized", (attempt) -> Reply.ok(payload));
        File dst = destination();
        assertUnpublished(download("/oversized", digest(payload), payload.length / 2, dst), dst);
        assertEquals(5, route.requests.get());
    }

    public void testEmptyAndHttpErrorTransfersNeverPublish() throws Exception {
        Route empty = server.add("/empty", (attempt) -> Reply.ok(new byte[0]));
        Route error = server.add("/error", (attempt) -> new Reply(503, 0, new byte[0], ""));
        File dst = destination();
        assertUnpublished(download("/empty", digest(payload), payload.length, dst), dst);
        assertUnpublished(download("/error", digest(payload), payload.length, dst), dst);
        assertEquals(5, empty.requests.get());
        assertEquals(5, error.requests.get());
    }

    public void testInvalidMetadataDoesNotStartDownload() throws Exception {
        Route route = server.add("/invalid", (attempt) -> Reply.ok(payload));
        File dst = destination();
        assertUnpublished(download("/invalid", "bad", payload.length, dst), dst);
        assertUnpublished(download("/invalid", digest(payload), 0, dst), dst);
        assertUnpublished(download("/invalid", digest(payload), Updater.MAX_APK_BYTES + 1, dst), dst);
        assertEquals(0, route.requests.get());
    }

    public void testFailedReplacementRetainsPreviouslyVerifiedDestination() throws Exception {
        File dst = destination(); write(dst, payload);
        byte[] corrupt = payload.clone(); corrupt[0] ^= 1;
        server.add("/bad-replacement", (attempt) -> Reply.ok(corrupt));
        Outcome outcome = download("/bad-replacement", digest(payload), payload.length, dst);
        assertEquals(0, outcome.successes);
        assertEquals(1, outcome.failures);
        assertEquals(digest(payload), ApkInstaller.sha256(dst));
        assertFalse(new File(dst.getPath() + ".part").exists());
    }

    public void testPendingLookupAndCleanupStayInsideIsolatedUpdateCache() throws Exception {
        File updates = new File(workspace, "updates"); assertTrue(updates.mkdirs());
        File old = new File(updates, "hongguo-tv-0.0.0.apk"); write(old, payload);
        File future = new File(updates, "hongguo-tv-999000001.1.1.apk"); write(future, payload);
        File unrelated = new File(updates, "fixture-note.txt"); write(unrelated, new byte[]{1});
        File part = new File(updates, "hongguo-tv-999000001.1.1.apk.part"); write(part, new byte[]{1});
        assertEquals(future, ApkInstaller.findPending(isolated, "999000001.1.1"));
        assertNull(ApkInstaller.findPending(isolated, "../../fixture-note"));
        assertNull(ApkInstaller.findPending(isolated, "999000001.1.2"));
        ApkInstaller.cleanOld(isolated);
        assertFalse(old.exists());
        assertTrue(future.exists()); assertTrue(unrelated.exists()); assertTrue(part.exists());
    }

    public void testProviderReadsOnlyValidUpdateFileAndRejectsWrites() throws Exception {
        File updates = new File(workspace, "updates"); assertTrue(updates.mkdirs());
        File apk = new File(updates, "hongguo-tv-999000001.1.1.apk"); write(apk, payload);
        ApkProvider provider = new ApkProvider();
        ProviderInfo info = new ProviderInfo(); info.authority = isolated.getPackageName() + ".apk";
        info.exported = false; info.grantUriPermissions = true;
        provider.attachInfo(isolated, info);
        Uri uri = Uri.parse("content://" + info.authority + "/" + apk.getName());
        try (Cursor cursor = provider.query(uri, null, null, null, null)) {
            assertNotNull(cursor); assertTrue(cursor.moveToFirst());
            assertEquals(apk.getName(), cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)));
            assertEquals(payload.length, cursor.getLong(cursor.getColumnIndexOrThrow(OpenableColumns.SIZE)));
        }
        try (ParcelFileDescriptor descriptor = provider.openFile(uri, "r")) {
            assertEquals(payload.length, descriptor.getStatSize());
        }
        try { provider.openFile(uri, "w"); fail("Update provider allowed writing"); }
        catch (FileNotFoundException expected) { }
        for (String bad : new String[]{"../fixture-note.txt", "%2E%2E%2Ffixture-note.txt", "arbitrary.apk", apk.getName() + "/x"}) {
            Uri invalid = Uri.parse("content://" + info.authority + "/" + bad);
            assertNull(provider.query(invalid, null, null, null, null));
            try { provider.openFile(invalid, "r"); fail("Update provider escaped its filename contract"); }
            catch (FileNotFoundException expected) { }
        }
    }

    public void testInstallerRejectsMalformedAndSameVersionPackagesWithoutLaunchingUi() throws Exception {
        Method matches = ApkInstaller.class.getDeclaredMethod("matchesInstalledApp", Context.class, File.class, String.class);
        matches.setAccessible(true);
        File invalid = destination(); write(invalid, payload);
        assertFalse((Boolean) matches.invoke(null, isolated, invalid, "999000001.1.1"));
        Context target = getInstrumentation().getTargetContext();
        File same = new File(target.getApplicationInfo().sourceDir);
        assertFalse((Boolean) matches.invoke(null, isolated, same, Updater.currentVersion(target)));
    }

    private JSONObject feed() throws Exception {
        String version = "999000001.1.1";
        JSONObject tv = new JSONObject().put("version", version).put("versionCode", 999000001)
                .put("url", "https://github.com/dddmiku/hongguo-tv/releases/download/v" + version
                        + "/hongguo-tv-" + version + ".APK")
                .put("sha256", digest(payload)).put("size", payload.length);
        return new JSONObject().put("platforms", new JSONObject().put("android-tv", tv));
    }

    private Updater.Result check(String... paths) throws Exception {
        String[] targets = array(Updater.class, "LATEST_URLS");
        String[] previous = targets.clone();
        try {
            for (int i = 0; i < targets.length; i++) targets[i] = server.url(paths[Math.min(i, paths.length - 1)]);
            return Updater.check(isolated);
        } finally { System.arraycopy(previous, 0, targets, 0, previous.length); }
    }

    public void testUpdateFeedInvalidMirrorFallsThroughToValidTvFeed() throws Exception {
        Route invalid = server.add("/invalid-feed", (attempt) -> Reply.ok("{}".getBytes(StandardCharsets.UTF_8)));
        byte[] json = feed().toString().getBytes(StandardCharsets.UTF_8);
        Route valid = server.add("/valid-feed", (attempt) -> Reply.ok(json));
        Updater.Result result = check("/invalid-feed", "/valid-feed");
        assertTrue(result.ok); assertTrue(result.updateAvailable);
        assertEquals("999000001.1.1", result.latest);
        assertEquals(1, invalid.requests.get()); assertEquals(1, valid.requests.get());
    }

    public void testUpdateFeedRedirectWorksAndOversizedFeedIsRejected() throws Exception {
        byte[] json = feed().toString().getBytes(StandardCharsets.UTF_8);
        Route valid = server.add("/feed", (attempt) -> Reply.ok(json));
        Route redirect = server.add("/feed-redirect", (attempt) -> Reply.redirect(server.url("/feed")));
        assertTrue(check("/feed-redirect").ok);
        assertEquals(1, redirect.requests.get()); assertEquals(1, valid.requests.get());
        Route huge = server.add("/huge-feed", (attempt) -> Reply.ok(new byte[300 * 1024]));
        assertFalse(check("/huge-feed").ok);
        assertEquals(5, huge.requests.get());
    }

    private interface Responder { Reply response(int attempt) throws Exception; }
    private static final class Reply {
        final int status, declaredLength;
        final byte[] bytes;
        final String location;
        Reply(int status, int declaredLength, byte[] bytes, String location) {
            this.status = status; this.declaredLength = declaredLength; this.bytes = bytes; this.location = location;
        }
        static Reply ok(byte[] bytes) { return new Reply(200, bytes.length, bytes, ""); }
        static Reply redirect(String location) { return new Reply(302, 0, new byte[0], location); }
    }
    private static final class Route {
        final Responder response;
        final AtomicInteger requests = new AtomicInteger();
        Route(Responder response) { this.response = response; }
    }
    private static final class LocalServer {
        final ServerSocket listener;
        final Map<String, Route> routes = new ConcurrentHashMap<>();
        final Set<Socket> sockets = ConcurrentHashMap.newKeySet();
        final ExecutorService workers = Executors.newCachedThreadPool();
        volatile boolean closed;
        LocalServer() throws Exception {
            listener = new ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"));
            Thread thread = new Thread(() -> {
                while (!closed) {
                    try {
                        Socket socket = listener.accept(); sockets.add(socket);
                        workers.execute(() -> serve(socket));
                    } catch (Exception ignored) { if (!closed) throw new AssertionError("Local fixture stopped"); }
                }
            }, "update-fixture-listener");
            thread.setDaemon(true); thread.start();
        }
        String url(String path) { return "http://127.0.0.1:" + listener.getLocalPort() + path; }
        Route add(String path, Responder response) { Route route = new Route(response); routes.put(path, route); return route; }
        static String line(BufferedInputStream input) throws Exception {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            for (int value; (value = input.read()) != -1 && value != '\n'; ) {
                if (value != '\r') bytes.write(value);
                if (bytes.size() > 8192) throw new IOException("Local header too long");
            }
            return new String(bytes.toByteArray(), StandardCharsets.US_ASCII);
        }
        void serve(Socket socket) {
            try (Socket connection = socket) {
                connection.setSoTimeout(10000);
                BufferedInputStream input = new BufferedInputStream(connection.getInputStream());
                String[] request = line(input).split(" ", 3);
                for (int i = 0; i < 32 && !line(input).isEmpty(); i++) { }
                Route route = request.length > 1 ? routes.get(request[1]) : null;
                Reply reply = route == null ? new Reply(404, 0, new byte[0], "")
                        : route.response.response(route.requests.incrementAndGet());
                String headers = "HTTP/1.1 " + reply.status + " Fixture\r\nContent-Length: "
                        + reply.declaredLength + "\r\nConnection: close\r\n"
                        + (reply.location.isEmpty() ? "" : "Location: " + reply.location + "\r\n") + "\r\n";
                OutputStream out = connection.getOutputStream();
                out.write(headers.getBytes(StandardCharsets.US_ASCII)); out.write(reply.bytes); out.flush();
            } catch (Exception ignored) {
                // The client deliberately disconnects oversized or invalid test responses early.
            } finally { sockets.remove(socket); }
        }
        void close() throws Exception {
            closed = true; listener.close();
            for (Socket socket : sockets) try { socket.close(); } catch (IOException ignored) { }
            workers.shutdownNow(); workers.awaitTermination(2, TimeUnit.SECONDS);
        }
    }
}
