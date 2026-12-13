package cn.hongguo.tv.account;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Per-installation identity; candidates are not published before validation and commit. */
public final class DeviceIdentity {
    private static final String PREFS = "hg_device";
    private static final String STATE_FILE = "installation-identity-v1.json";
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "hg-installation-identity");
        thread.setDaemon(true);
        return thread;
    });
    private static volatile Published published;
    private static volatile FutureTask<Void> attempt;
    private static volatile String diagnostic = "NOT_STARTED";

    private DeviceIdentity() { }

    /** Starts at most one attempt in this process. Never blocks the main thread. */
    public static synchronized void begin(Context context) {
        if (attempt != null) return;
        final Context application = context.getApplicationContext();
        diagnostic = "LOADING";
        attempt = new FutureTask<>(() -> { initialize(application); return null; });
        WORKER.execute(attempt);
    }

    /** Compatibility accessor: no I/O, no wait, no network on the caller thread. */
    public static String[] load(Context context) {
        begin(context);
        Published value = published;
        if (value == null) throw new IllegalStateException("设备身份尚未就绪，请稍后重试");
        return value.tuple.clone();
    }

    /** Waits only on a worker, returning a coherent five-field snapshot. */
    public static String[] awaitReady(Context context) throws IOException {
        return awaitSnapshot(context).tuple();
    }

    /** One publication read binds the tuple and migration flag for a whole request. */
    public static Snapshot awaitSnapshot(Context context) throws IOException {
        begin(context);
        Published value = published;
        if (value != null) return new Snapshot(value.tuple, value.migrated);
        if (Looper.myLooper() == Looper.getMainLooper()) throw unavailable("MAIN_THREAD");
        try { attempt.get(35, TimeUnit.SECONDS); }
        catch (InterruptedException error) { Thread.currentThread().interrupt(); throw unavailable("INTERRUPTED"); }
        catch (ExecutionException error) { throw unavailable("INITIALIZE"); }
        catch (TimeoutException error) { throw unavailable("PENDING"); }
        value = published;
        if (value == null) throw unavailable(diagnostic);
        return new Snapshot(value.tuple, value.migrated);
    }

    public static boolean isMigrated() {
        Published value = published;
        return value != null && value.migrated;
    }

    /** Fixed stage only; no tuple, account, URL or response material. */
    public static String status() { return diagnostic; }

    static String[] contentIdentity(Context context) {
        String[] value = load(context);
        return new String[]{value[1], value[2]};
    }

    private static void initialize(Context context) {
        final String[] registrationFailure = new String[1];
        try {
            DeviceIdentityMigration.FileStorage files = new DeviceIdentityMigration.FileStorage(
                    new File(context.getNoBackupFilesDir(), STATE_FILE));
            SharedPreferences preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String[] legacy = legacy(preferences);
            DeviceIdentityMigration.Snapshot initial;
            try (DeviceIdentityMigration.Lease ignored = files.lock()) { initial = files.load(); }
            if (initial != null) {
                if (initial.phase() == DeviceIdentityMigration.Phase.COMMITTED) {
                    publish(initial.active(), initial.seed(), null, true);
                    diagnostic = "READY";
                    return;
                }
                if (initial.active() != null) publish(initial.active(), initial.seed(), legacy, false);
            }
            DeviceIdentityMigration.Identity legacyIdentity = initial == null && legacy != null
                    ? new DeviceIdentityMigration.Identity(legacy[0], legacy[1], legacy[2]) : null;
            final String[] legacySnapshot = legacy;
            DeviceIdentityMigration.Storage storage = new DeviceIdentityMigration.Storage() {
                @Override public DeviceIdentityMigration.Lease lock() throws IOException { return files.lock(); }
                @Override public DeviceIdentityMigration.Snapshot load() throws IOException { return files.load(); }
                @Override public void save(DeviceIdentityMigration.Snapshot state) throws IOException {
                    files.save(state);
                    // Only the durable old tuple is exposed before validation.
                    if (state.phase() != DeviceIdentityMigration.Phase.COMMITTED && state.active() != null)
                        publish(state.active(), state.seed(), legacySnapshot, false);
                }
            };
            // Unsupported ABIs or a missing/corrupt local library must not
            // consume the durable registration callback budget.
            DeviceIdentityMigration.Registrar registrar = DeviceRegistration.isRuntimeAvailable(context)
                    ? DeviceRegistration.registrar(context) : null;
            new DeviceIdentityMigration(storage, withDiagnostics(registrar, registrationFailure), candidate -> {
                diagnostic = "VALIDATING";
                return cn.hongguo.tv.api.Api.validateIdentity(context, candidate);
            }).ensureIdentity(legacyIdentity);
            DeviceIdentityMigration.Snapshot committed;
            try (DeviceIdentityMigration.Lease ignored = files.lock()) { committed = files.load(); }
            if (committed == null || committed.phase() != DeviceIdentityMigration.Phase.COMMITTED)
                throw unavailable("COMMIT");
            publish(committed.active(), committed.seed(), null, true);
            diagnostic = "READY";
        } catch (DeviceIdentityMigration.MigrationException error) {
            diagnostic = (published == null ? "PENDING_" : "LEGACY_")
                    + (registrationFailure[0] == null ? error.code() : registrationFailure[0]);
        } catch (Exception | LinkageError error) {
            diagnostic = published == null ? "PENDING_STORAGE" : "LEGACY_PENDING";
        }
    }

    static DeviceIdentityMigration.Registrar withDiagnostics(
            DeviceIdentityMigration.Registrar registrar, String[] registrationFailure) {
        // The state machine reserves a durable attempt for every non-null callback.
        if (registrar == null) return null;
        return seed -> {
            diagnostic = "REGISTERING";
            try { return registrar.register(seed); }
            catch (DeviceRegistration.RegistrationException error) {
                registrationFailure[0] = "REGISTER_" + error.code();
                throw error;
            }
        };
    }

    private static void publish(DeviceIdentityMigration.Identity identity, DeviceIdentityMigration.Seed seed,
                                String[] old, boolean migrated) {
        boolean sameOld = old != null && old.length == 5 && old[0].equals(identity.deviceId())
                && old[1].equals(identity.installId()) && old[2].equals(identity.cdid());
        String normal = sameOld && session(old[3]) ? old[3] : seed.installationId() + "#1";
        String cold = sameOld && session(old[4]) ? old[4] : seed.requestId();
        published = new Published(new String[]{identity.deviceId(), identity.installId(), identity.cdid(), normal, cold}, migrated);
    }

    private static String[] legacy(SharedPreferences preferences) {
        String[] tuple = {preferences.getString("device_id", ""), preferences.getString("iid", ""),
                preferences.getString("cdid", ""), preferences.getString("normal_session_id", ""),
                preferences.getString("cold_start_session_id", "")};
        try { new DeviceIdentityMigration.Identity(tuple[0], tuple[1], tuple[2]); }
        catch (IllegalArgumentException error) { return null; }
        return tuple;
    }

    private static boolean session(String value) {
        return value != null && !value.isEmpty() && value.length() <= 256
                && value.indexOf('\r') < 0 && value.indexOf('\n') < 0;
    }

    private static IOException unavailable(String code) { return new IOException("设备身份暂不可用（" + code + "）"); }

    /** Immutable request context; neither its input nor returned arrays can mutate it. */
    public static final class Snapshot {
        private final String[] tuple;
        private final boolean migrated;
        private Snapshot(String[] tuple, boolean migrated) {
            this.tuple = tuple.clone();
            this.migrated = migrated;
        }
        public String[] tuple() { return tuple.clone(); }
        public boolean migrated() { return migrated; }
        @Override public String toString() { return "IdentitySnapshot[private]"; }
    }

    private static final class Published {
        private final String[] tuple;
        private final boolean migrated;
        private Published(String[] tuple, boolean migrated) { this.tuple = tuple; this.migrated = migrated; }
    }
}
