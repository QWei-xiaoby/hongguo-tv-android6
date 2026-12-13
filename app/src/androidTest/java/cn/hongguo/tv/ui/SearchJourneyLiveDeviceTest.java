package cn.hongguo.tv.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import android.view.KeyEvent;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import cn.hongguo.tv.cache.HistoryStore;
import cn.hongguo.tv.cache.WatchRecord;
import cn.hongguo.tv.api.Api;
import cn.hongguo.tv.api.SearchProtocol;
import cn.hongguo.tv.sign.RequestSigner;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/** One real anonymous search -> result click -> detail -> original player journey.
 * Surface samples stay in memory; evidence contains only fixed labels and counts.
 */
public final class SearchJourneyLiveDeviceTest extends InstrumentationTestCase {
    private static final String QUERY = "重生";
    private static final Pattern TOTAL = Pattern.compile("全 ([0-9]{1,5}) 集");
    private static final Pattern FIRST_ACTION = Pattern.compile("立即播放|从第一集看|从第 [0-9]{1,5} 集看");
    private SearchActivity search;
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

    @Override protected void tearDown() throws Exception {
        try {
            if (player == null && playerMonitor != null) {
                Activity last = playerMonitor.getLastActivity();
                if (last instanceof PlayerActivity) player = (PlayerActivity) last;
            }
            if (player != null) QaAccountFixture.finish(getInstrumentation(), player);
            if (search != null && !main(search::isDestroyed)) {
                if (detail().showing) getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
                QaAccountFixture.finish(getInstrumentation(), search);
            }
            QaAccountFixture.requireAnonymous(getInstrumentation().getTargetContext());
        } finally {
            if (playerMonitor != null) getInstrumentation().removeMonitor(playerMonitor);
            if (volumeCaptured) audio.setStreamVolume(AudioManager.STREAM_MUSIC, previousVolume, 0);
            super.tearDown();
        }
    }

    private <T> T main(Supplier<T> action) {
        FutureTask<T> task = new FutureTask<>(action::get);
        getInstrumentation().runOnMainSync(task);
        try { return task.get(); }
        catch (Exception error) { throw new AssertionError("Journey UI operation failed"); }
    }

    private Object field(Class<?> owner, Object target, String name) {
        try {
            Field value = owner.getDeclaredField(name);
            value.setAccessible(true);
            return value.get(target);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError("Journey observation field unavailable");
        }
    }

    private Object playerField(String name) { return field(PlayerActivity.class, player, name); }
    private LinearLayout results() { return (LinearLayout) field(SearchActivity.class, search, "results"); }
    private String searchStatus() {
        return ((TextView) field(SearchActivity.class, search, "status")).getText().toString();
    }

    private void report(String stage, boolean success, Bundle fields) {
        Bundle status = fields == null ? new Bundle() : fields;
        status.putString("journeyStage", stage);
        status.putBoolean("journeySucceeded", success);
        getInstrumentation().sendStatus(2, status);
    }

    private String query() {
        Bundle args = ((android.test.InstrumentationTestRunner) getInstrumentation()).getArguments();
        return args.getString("searchQuery", QUERY);
    }

    private void waitForSearch() throws Exception {
        long deadline = SystemClock.elapsedRealtime() + 120000;
        while (SystemClock.elapsedRealtime() < deadline) {
            String state = main(this::searchStatus);
            if (!state.isEmpty() && !"搜索中…".equals(state)) return;
            Thread.sleep(100);
        }
        throw new AssertionError("Production search did not complete");
    }

    private boolean hasSearchResults() {
        return main(() -> searchStatus().startsWith("找到 ") && results().getChildCount() > 0
                && results().getChildAt(0) instanceof LinearLayout);
    }

    public void testProductionSearchOpensDetailAndDecodesSelectedEpisode() throws Exception {
        Context context = getInstrumentation().getTargetContext();
        search = (SearchActivity) getInstrumentation().startActivitySync(
                new Intent(context, SearchActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        assertSame("Journey must use the original search activity", SearchActivity.class, search.getClass());
        assertTrue("Search submit button could not receive focus", main(() -> {
            ((EditText) field(SearchActivity.class, search, "input")).setText(query());
            return ((Button) field(SearchActivity.class, search, "go")).requestFocus();
        }));
        getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
        waitForSearch();
        Bundle arguments = ((android.test.InstrumentationTestRunner) getInstrumentation()).getArguments();
        boolean firstFound = hasSearchResults();
        boolean manualRetry = "true".equals(arguments.getString("manualRetry"));
        boolean retried = false;
        if (manualRetry) {
            Bundle initial = new Bundle();
            initial.putBoolean("initialSearchSucceeded", firstFound);
            initial.putBoolean("signerReady", RequestSigner.isReady());
            initial.putInt("resultCount", main(() -> firstFound ? results().getChildCount() : 0));
            report("before-manual-retry", firstFound, initial);
            if (!firstFound) {
                assertTrue("The production retry button did not receive remote focus", main(() -> {
                    if (results().getChildCount() != 1 || !(results().getChildAt(0) instanceof TextView)) return false;
                    TextView retry = (TextView) results().getChildAt(0);
                    return "重试搜索".contentEquals(retry.getText()) && retry.isEnabled() && retry.requestFocus();
                }));
                getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
                retried = true;
                waitForSearch();
            }
        }
        final boolean found = hasSearchResults();
        Bundle searchEvidence = new Bundle();
        searchEvidence.putBoolean("initialSearchSucceeded", firstFound);
        searchEvidence.putBoolean("manualRetryRequested", manualRetry);
        searchEvidence.putBoolean("manualRetryExecuted", retried);
        searchEvidence.putInt("manualRetryActions", retried ? 1 : 0);
        searchEvidence.putInt("resultCount", main(() -> found ? results().getChildCount() : 0));
        searchEvidence.putBoolean("websiteWarningShown", main(() -> searchStatus().contains("官网")));
        searchEvidence.putBoolean("restrictedCodeShown", main(() -> searchStatus().contains("101144")));
        searchEvidence.putBoolean("signerReady", RequestSigner.isReady());
        searchEvidence.putBoolean("suggestionSourceShown", main(() -> searchStatus().contains("官网建议")));
        searchEvidence.putBoolean("allTitlesLiterallyMatchQuery", main(() -> {
            if (!found) return false;
            for (int i = 0; i < results().getChildCount(); i++) {
                String candidate = String.valueOf(results().getChildAt(i).getContentDescription());
                if (!candidate.replaceAll("[\\p{Punct}，。！？、\\s]", "").contains(query())) return false;
            }
            return true;
        }));
        searchEvidence.putBoolean("firstTitleLiterallyMatchesQuery", main(() -> found
                && String.valueOf(results().getChildAt(0).getContentDescription())
                .replaceAll("[\\p{Punct}，。！？、\\s]", "").contains(query())));
        searchEvidence.putInt("literalTitleMatchCount", main(() -> {
            int count = 0;
            if (found) for (int index = 0; index < results().getChildCount(); index++) {
                String title = String.valueOf(results().getChildAt(index).getContentDescription());
                if (title.replaceAll("[\\p{Punct}，。！？、\\s]", "").contains(query())) count++;
            }
            return count;
        }));
        report("search-results", found, searchEvidence);
        assertTrue("The TV native signer did not initialize during production search", RequestSigner.isReady());
        assertTrue("Production search did not return selectable series", found);
        assertTrue("The selected first result must literally match this verification query",
                searchEvidence.getBoolean("firstTitleLiterallyMatchesQuery"));

        String selectedTitle = main(() -> results().getChildAt(0).getContentDescription().toString());
        Api.Series selectedSearchObject = main(() -> selectedSearchObject(results().getChildAt(0)));
        String selectedSearchId = selectedSearchObject.seriesId;
        assertTrue("The displayed title must belong to the actual selected UI object",
                selectedTitle.equals(selectedSearchObject.title));
        assertTrue("The selected UI object must have a canonical identity",
                selectedSearchId != null && selectedSearchId.matches("[0-9]{8,24}"));
        // Official semantic search can return related names without the
        // literal keyword. Verify the selected row's actual response identity,
        // not a requirement that every returned title contain that keyword.
        SearchProtocol.Page confirmed = SearchProtocol.page(new Api(context).search(query()));
        boolean confirmedSelection = false;
        for (Api.Series candidate : confirmed.items) {
            if (selectedSearchId.equals(candidate.seriesId) && selectedTitle.equals(candidate.title))
                confirmedSelection = true;
        }
        assertTrue("The actual selected UI identity and title must remain in a real search response", confirmedSelection);
        assertTrue("Search result could not receive remote focus", main(() -> results().getChildAt(0).requestFocus()));
        getInstrumentation().waitForIdleSync();
        getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);

        DetailSnapshot detail = waitForDetail();
        boolean titleMatched = detail.texts.contains(selectedTitle);
        Bundle detailEvidence = new Bundle();
        detailEvidence.putBoolean("detailOpenedByResult", detail.showing);
        detailEvidence.putBoolean("selectedTitlePresentInDetail", titleMatched);
        detailEvidence.putInt("detailEpisodeCount", detail.total);
        report("detail-ready", detail.ready && titleMatched && detail.total > 0, detailEvidence);
        assertTrue("Selected result did not open its ready detail", detail.ready && titleMatched && detail.total > 0);
        assertTrue("Detail first-episode action could not be activated", clickDetailFirst());

        Activity launched = playerMonitor.waitForActivityWithTimeout(30000);
        assertTrue("Detail did not launch the original player", launched != null && launched.getClass() == PlayerActivity.class);
        player = (PlayerActivity) launched;
        Intent playback = main(player::getIntent);
        String series = playback.getStringExtra(PlayerActivity.EXTRA_SERIES_ID);
        String title = playback.getStringExtra(PlayerActivity.EXTRA_TITLE);
        JSONArray episodes = new JSONArray(playback.getStringExtra(PlayerActivity.EXTRA_EPISODES));
        assertTrue("Detail passed an invalid series identity", series != null && series.matches("[0-9]{8,24}"));
        boolean sameSelection = selectedSearchId.equals(series);
        Bundle selectedIdentity = new Bundle();
        selectedIdentity.putBoolean("selectedSearchIdentityMatchesPlayer", sameSelection);
        report("search-detail-player-identity", sameSelection, selectedIdentity);
        assertTrue("The selected search work and detail-launched player must have the same identity", sameSelection);
        assertTrue("Player title does not match the displayed detail", title != null && detail.texts.contains(title));
        assertEquals("Detail and player episode counts differ", detail.total, episodes.length());
        int start = playback.getIntExtra(PlayerActivity.EXTRA_START_INDEX, -1);
        assertEquals("First-episode detail action selected a different entry", 0, start);
        JSONObject first = episodes.getJSONObject(start);
        assertTrue("Detail passed an invalid episode identity", first.optString("vid").matches("[0-9]{8,24}"));
        assertTrue("Detail passed an invalid episode number", first.optInt("num") > 0);
        int number = first.getInt("num");

        waitForPlayer(series, start);
        Bundle media = observeSurface(series, start);
        boolean presented = media.getBoolean("surfaceChanged") && media.getBoolean("surfaceNonBlank")
                && media.getInt("positionAdvanceMillis") >= 1000 && media.getLong("observationMillis") >= 1200;
        report("actual-playback", presented, media);
        assertTrue("Selected episode did not present changing surface pixels with an advancing media clock", presented);

        int finalIndex = start;
        JSONObject finalEpisode = first;
        Bundle args = ((android.test.InstrumentationTestRunner) getInstrumentation()).getArguments();
        if ("true".equals(args.getString("verifyNext"))) {
            assertTrue("Selected series has no next episode", episodes.length() > start + 1);
            selectNextEpisodeWithRemote(start, episodes.length());
            waitForPlayer(series, start + 1);
            Bundle nextMedia = observeSurface(series, start + 1);
            boolean nextPresented = nextMedia.getBoolean("surfaceChanged") && nextMedia.getBoolean("surfaceNonBlank")
                    && nextMedia.getInt("positionAdvanceMillis") >= 1000;
            nextMedia.putBoolean("correctNextIndex", main(() -> (Integer) playerField("index") == start + 1));
            report("next-episode-playback", nextPresented, nextMedia);
            assertTrue("Next episode did not present changing pixels and advancing clock", nextPresented);
            assertTrue(nextMedia.getBoolean("correctNextIndex"));
            finalIndex = start + 1;
            finalEpisode = episodes.getJSONObject(finalIndex);
        }

        // A real finish drives onPause/onDestroy and persists the production history.
        QaAccountFixture.finish(getInstrumentation(), player);
        WatchRecord history = HistoryStore.get(context).find("local", series);
        boolean saved = history != null && finalEpisode.optInt("num") == history.episode && finalEpisode.optString("vid").equals(history.vid)
                && history.position > 0 && history.duration > 0;
        Bundle historyEvidence = new Bundle();
        historyEvidence.putBoolean("selectedEpisodeHistorySaved", saved);
        historyEvidence.putInt("finalEpisodeIndex", finalIndex);
        report("local-history", saved, historyEvidence);
        assertTrue("Production player did not save the selected episode's local position", saved);
        QaAccountFixture.requireAnonymous(context);
    }

    /** Read the Api.Series captured by the existing production click listener. */
    private Api.Series selectedSearchObject(View row) {
        if (row.getTag() instanceof Api.Series) return (Api.Series) row.getTag();
        try {
            Field infoField = View.class.getDeclaredField("mListenerInfo");
            infoField.setAccessible(true);
            Object info = infoField.get(row);
            if (info == null) throw new AssertionError("Selected search row has no click listener state");
            Field clickField = info.getClass().getDeclaredField("mOnClickListener");
            clickField.setAccessible(true);
            Object click = clickField.get(info);
            if (click == null) throw new AssertionError("Selected search row has no production click listener");
            Api.Series selected = null;
            for (Field captured : click.getClass().getDeclaredFields()) {
                if (!Api.Series.class.isAssignableFrom(captured.getType())) continue;
                captured.setAccessible(true);
                Object value = captured.get(click);
                if (!(value instanceof Api.Series)) continue;
                if (selected != null && selected != value)
                    throw new AssertionError("Selected search row captured ambiguous objects");
                selected = (Api.Series) value;
            }
            if (selected == null) throw new AssertionError("Selected search identity is not observable");
            return selected;
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("Selected search identity observation is unavailable");
        }
    }

    private void selectNextEpisodeWithRemote(int start, int count) throws Exception {
        getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);
        long deadline = SystemClock.elapsedRealtime() + 10000;
        while (SystemClock.elapsedRealtime() < deadline && !main(() -> {
            AlertDialog picker = (AlertDialog) playerField("episodePicker");
            return picker != null && picker.isShowing() && picker.getListView() != null;
        })) Thread.sleep(50);
        assertTrue("Remote down did not open the production episode picker", main(() -> {
            AlertDialog picker = (AlertDialog) playerField("episodePicker");
            if (picker == null || !picker.isShowing()) return false;
            ListView list = picker.getListView();
            return list != null && list.getCount() == count && list.getCheckedItemPosition() == start;
        }));
        int target = start + 1;
        int navigationKeys = 0;
        while (navigationKeys < 3 && main(() ->
                ((AlertDialog) playerField("episodePicker")).getListView().getSelectedItemPosition()) != target) {
            getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);
            getInstrumentation().waitForIdleSync();
            navigationKeys++;
        }
        assertEquals("Remote navigation did not focus the next episode", target, (int) main(() ->
                ((AlertDialog) playerField("episodePicker")).getListView().getSelectedItemPosition()));
        assertEquals("Navigation changed playback before confirm", start, (int) main(() -> playerField("index")));
        getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
        getInstrumentation().waitForIdleSync();
        boolean dismissed = main(() -> !((AlertDialog) playerField("episodePicker")).isShowing());
        Bundle evidence = new Bundle();
        evidence.putBoolean("productionEpisodePickerOpened", true);
        evidence.putBoolean("pickerDismissedAfterRemoteConfirm", dismissed);
        evidence.putInt("navigationDownKeys", navigationKeys);
        evidence.putInt("selectedEpisodeIndex", target);
        report("remote-episode-selection", dismissed, evidence);
        assertTrue("Remote confirm did not dismiss the episode picker", dismissed);
    }

    private static final class DetailSnapshot {
        boolean showing, ready, failed;
        int total;
        final List<String> texts = new ArrayList<>();
    }

    private DetailSnapshot detail() {
        DetailSnapshot snapshot = new DetailSnapshot();
        AccessibilityNodeInfo root = getInstrumentation().getUiAutomation().getRootInActiveWindow();
        if (root == null) return snapshot;
        try {
            if (getInstrumentation().getTargetContext().getPackageName().contentEquals(root.getPackageName()))
                inspectDetail(root, snapshot);
        }
        finally { root.recycle(); }
        return snapshot;
    }

    private void inspectDetail(AccessibilityNodeInfo node, DetailSnapshot snapshot) {
        CharSequence raw = node.getText();
        String text = raw == null ? "" : raw.toString();
        if (!text.isEmpty()) snapshot.texts.add(text);
        if ("故事详情".equals(text)) snapshot.showing = true;
        Matcher count = TOTAL.matcher(text);
        if (count.find()) snapshot.total = Integer.parseInt(count.group(1));
        if (FIRST_ACTION.matcher(text).matches() && node.isEnabled() && node.isClickable()) snapshot.ready = true;
        if (text.startsWith("这一季暂时加载失败") || text.startsWith("暂时没有可播放的剧集")) snapshot.failed = true;
        for (int index = 0; index < node.getChildCount(); index++) {
            AccessibilityNodeInfo child = node.getChild(index);
            if (child == null) continue;
            try { inspectDetail(child, snapshot); }
            finally { child.recycle(); }
        }
    }

    private DetailSnapshot waitForDetail() throws Exception {
        long deadline = SystemClock.elapsedRealtime() + 120000;
        DetailSnapshot snapshot = null;
        while (SystemClock.elapsedRealtime() < deadline) {
            snapshot = detail();
            if (snapshot.showing && (snapshot.failed || snapshot.ready && snapshot.total > 0)) return snapshot;
            Thread.sleep(100);
        }
        report("detail-timeout", false, null);
        throw new AssertionError("Selected result detail did not become playable");
    }

    private boolean clickDetailFirst() {
        AccessibilityNodeInfo root = getInstrumentation().getUiAutomation().getRootInActiveWindow();
        if (root == null) return false;
        try {
            return getInstrumentation().getTargetContext().getPackageName().contentEquals(root.getPackageName())
                    && clickFirst(root);
        }
        finally { root.recycle(); }
    }

    private boolean clickFirst(AccessibilityNodeInfo node) {
        CharSequence raw = node.getText();
        if (raw != null && FIRST_ACTION.matcher(raw.toString()).matches() && node.isEnabled() && node.isClickable())
            return node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        for (int index = 0; index < node.getChildCount(); index++) {
            AccessibilityNodeInfo child = node.getChild(index);
            if (child == null) continue;
            try { if (clickFirst(child)) return true; }
            finally { child.recycle(); }
        }
        return false;
    }

    private boolean playing(String series, int index) {
        try {
            MediaPlayer decoder = (MediaPlayer) playerField("player");
            SurfaceView surface = (SurfaceView) playerField("surface");
            return !player.isFinishing() && !player.isDestroyed() && series.equals(playerField("seriesId"))
                    && index == (Integer) playerField("index") && (Boolean) playerField("foreground")
                    && (Boolean) playerField("prepared") && surface != null && surface.isShown()
                    && surface.getHolder().getSurface().isValid() && decoder != null && decoder.isPlaying()
                    && decoder.getVideoWidth() > 0 && decoder.getVideoHeight() > 0 && decoder.getCurrentPosition() >= 750;
        } catch (IllegalStateException error) { return false; }
    }

    private void waitForPlayer(String series, int index) throws Exception {
        Bundle args = ((android.test.InstrumentationTestRunner) getInstrumentation()).getArguments();
        int waitSeconds = 180;
        // am instrument passes ordinary -e values as strings.
        String configuredWait = args.getString("playerWaitSeconds");
        if (configuredWait != null) {
            try { waitSeconds = Math.min(180, Math.max(15, Integer.parseInt(configuredWait))); }
            catch (NumberFormatException ignored) { }
        }
        long deadline = SystemClock.elapsedRealtime() + waitSeconds * 1000L;
        long lastReport = 0;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (main(() -> playing(series, index))) return;
            if (SystemClock.elapsedRealtime() - lastReport >= 15000) {
                Bundle diagnostic = playbackDiagnostics(series, index);
                report("player-wait-state", false, diagnostic);
                lastReport = SystemClock.elapsedRealtime();
                if (diagnostic.getBoolean("terminalFailure"))
                    throw new AssertionError("Selected episode preparation reached a terminal failure; see fixed state evidence");
            }
            Thread.sleep(100);
        }
        report("player-timeout", false, playbackDiagnostics(series, index));
        throw new AssertionError("Selected episode did not start its original decoder");
    }

    /** Fixed categories only: never send raw UI errors, identities, URLs or stack traces. */
    private Bundle playbackDiagnostics(String series, int index) {
        Bundle result = main(() -> {
            Bundle fields = new Bundle();
            String status = ((TextView) playerField("status")).getText().toString();
            String stage = status.contains("下载中") ? "download" : status.contains("解密中") ? "decrypt"
                    : status.contains("重新连接片源") ? "refresh-model" : status.contains("已缓存") ? "cache"
                    : status.contains("就绪") ? "ready" : status.contains("播放中") ? "playing"
                    : status.contains("准备中") ? "model-or-preparation" : status.startsWith("✗") ? "failed" : "other";
            fields.putString("fixedPlaybackStage", stage);
            fields.putBoolean("expectedSeries", series.equals(playerField("seriesId")));
            fields.putBoolean("expectedIndex", index == (Integer) playerField("index"));
            fields.putBoolean("foreground", (Boolean) playerField("foreground"));
            fields.putBoolean("prepared", (Boolean) playerField("prepared"));
            fields.putBoolean("surfaceReady", (Boolean) playerField("surfaceReady"));
            fields.putBoolean("pendingFile", playerField("pendingFile") != null);
            fields.putBoolean("activeEpisodeLoad", playerField("activeEpisodeLoad") != null);
            fields.putBoolean("decoderPresent", playerField("player") != null);
            fields.putBoolean("finishing", player.isFinishing());
            fields.putBoolean("destroyed", player.isDestroyed());
            fields.putBoolean("terminalFailure", "failed".equals(stage) && playerField("activeEpisodeLoad") == null);
            fields.putBoolean("proxyHostPropertyPresent", !System.getProperty("https.proxyHost", "").isEmpty()
                    || !System.getProperty("http.proxyHost", "").isEmpty());
            fields.putBoolean("networkTimeoutIndicated", status.contains("timed out") || status.contains("Timeout"));
            fields.putBoolean("connectionRefusedIndicated", status.contains("ECONNREFUSED") || status.contains("Connection refused"));
            fields.putBoolean("dnsFailureIndicated", status.contains("Unable to resolve") || status.contains("UnknownHost"));
            fields.putBoolean("allSourcesFailedIndicated", status.contains("各播放线路暂时不可用"));
            try {
                List<java.net.Proxy> routes = java.net.ProxySelector.getDefault().select(
                        new java.net.URI("https://reading.snssdk.com/"));
                fields.putBoolean("defaultHttpsRouteDirect", !routes.isEmpty() && routes.get(0).type() == java.net.Proxy.Type.DIRECT);
            } catch (Exception ignored) { fields.putBoolean("defaultHttpsRouteInspectionFailed", true); }
            return fields;
        });
        int workers = 0;
        for (Map.Entry<Thread, StackTraceElement[]> entry : Thread.getAllStackTraces().entrySet()) {
            if (!"episode-load".equals(entry.getKey().getName())) continue;
            workers++;
            if (entry.getKey().getState() == Thread.State.BLOCKED) result.putBoolean("episodeWorkerBlocked", true);
            for (StackTraceElement frame : entry.getValue()) {
                String owner = frame.getClassName(), method = frame.getMethodName();
                if (owner.equals("cn.hongguo.tv.api.Api") && method.equals("videoModel")) result.putBoolean("workerInVideoModel", true);
                if (owner.equals("cn.hongguo.tv.media.EpisodePreparer") && method.equals("download")) result.putBoolean("workerInDownload", true);
                if (owner.equals("cn.hongguo.tv.media.EpisodePreparer") && method.equals("readableVideo")) result.putBoolean("workerInVideoValidation", true);
                if (owner.equals("cn.hongguo.tv.media.Decryptor")) result.putBoolean("workerInDecrypt", true);
                if (owner.contains("Socket") && method.toLowerCase(java.util.Locale.ROOT).contains("read")) result.putBoolean("workerInSocketRead", true);
                if (owner.equals("cn.hongguo.tv.net.Http")) result.putBoolean("workerInModelHttp", true);
            }
        }
        result.putInt("episodeLoadWorkers", workers);
        return result;
    }

    private Bitmap copySurface() throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
        CountDownLatch done = new CountDownLatch(1);
        AtomicInteger result = new AtomicInteger(-1);
        try {
            main(() -> {
                PixelCopy.request((SurfaceView) playerField("surface"), bitmap,
                        code -> { result.set(code); done.countDown(); }, new Handler(Looper.getMainLooper()));
                return null;
            });
            assertTrue("Surface sample did not complete", done.await(3, TimeUnit.SECONDS));
            assertEquals("Surface sample failed", PixelCopy.SUCCESS, result.get());
            return bitmap;
        } catch (Exception | AssertionError error) {
            bitmap.recycle();
            throw error;
        }
    }

    private static boolean nonBlank(Bitmap bitmap) {
        int bright = 0;
        for (int y = 0; y < bitmap.getHeight(); y += 2) for (int x = 0; x < bitmap.getWidth(); x += 2) {
            int pixel = bitmap.getPixel(x, y);
            if ((pixel >>> 16 & 255) > 12 || (pixel >>> 8 & 255) > 12 || (pixel & 255) > 12) bright++;
        }
        return bright >= 64;
    }

    private static boolean changed(Bitmap before, Bitmap after) {
        int changed = 0, energy = 0;
        for (int y = 0; y < before.getHeight(); y += 2) for (int x = 0; x < before.getWidth(); x += 2) {
            int a = before.getPixel(x, y), b = after.getPixel(x, y);
            int delta = Math.abs((a >>> 16 & 255) - (b >>> 16 & 255))
                    + Math.abs((a >>> 8 & 255) - (b >>> 8 & 255)) + Math.abs((a & 255) - (b & 255));
            if (delta > 12) { changed++; energy += delta; }
        }
        return changed >= 8 && energy >= 512;
    }

    private Bundle observeSurface(String series, int index) throws Exception {
        MediaPlayer decoder = main(() -> (MediaPlayer) playerField("player"));
        int firstPosition = main(decoder::getCurrentPosition);
        long began = SystemClock.elapsedRealtime();
        Bitmap previous = null;
        int copies = 0, changes = 0, visible = 0;
        try {
            previous = copySurface(); copies++;
            if (nonBlank(previous)) visible++;
            while (SystemClock.elapsedRealtime() - began < 8000) {
                Thread.sleep(350);
                assertTrue("Decoder target changed during surface sampling", main(() ->
                        playerField("player") == decoder && playing(series, index)));
                Bitmap next = copySurface(); copies++;
                try {
                    if (nonBlank(next)) visible++;
                    if (changed(previous, next)) changes++;
                } finally { previous.recycle(); previous = next; }
                int advanced = main(decoder::getCurrentPosition) - firstPosition;
                if (SystemClock.elapsedRealtime() - began >= 1500 && advanced >= 1000 && changes > 0 && visible > 0) break;
            }
            Bundle evidence = new Bundle();
            evidence.putInt("surfaceCopies", copies);
            evidence.putInt("changedSurfacePairs", changes);
            evidence.putBoolean("surfaceChanged", changes > 0);
            evidence.putBoolean("surfaceNonBlank", visible > 0);
            evidence.putInt("positionAdvanceMillis", main(decoder::getCurrentPosition) - firstPosition);
            evidence.putLong("observationMillis", SystemClock.elapsedRealtime() - began);
            evidence.putInt("decodedWidth", main(decoder::getVideoWidth));
            evidence.putInt("decodedHeight", main(decoder::getVideoHeight));
            return evidence;
        } finally { if (previous != null) previous.recycle(); }
    }
}
