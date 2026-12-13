package cn.hongguo.tv.account;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import org.junit.Test;

import static org.junit.Assert.*;

public class DeviceIdentityMigrationTest {
    private static final DeviceIdentityMigration.Identity LEGACY =
            new DeviceIdentityMigration.Identity("11111111", "22222222", "legacy-fixture");

    @Test public void candidateIsPersistedAndValidatedBeforeReplacingLegacyIdentity() throws Exception {
        MemoryStorage storage = new MemoryStorage();
        DeviceIdentityMigration.Seed seed = seed("first");
        DeviceIdentityMigration migration = new DeviceIdentityMigration(storage, pending -> {
            assertSame(seed, pending);
            assertEquals(DeviceIdentityMigration.Phase.PENDING, storage.state.phase());
            assertSame(LEGACY, storage.state.active());
            return registration();
        }, candidate -> {
            assertEquals(DeviceIdentityMigration.Phase.REGISTERED, storage.state.phase());
            assertSame(LEGACY, storage.state.active());
            assertSame(candidate, storage.state.candidate());
            assertEquals(seed.cdid(), candidate.cdid());
            return true;
        }, () -> seed);

        DeviceIdentityMigration.Identity selected = migration.ensureIdentity(LEGACY);

        assertEquals(DeviceIdentityMigration.Phase.COMMITTED, storage.state.phase());
        assertEquals(DeviceIdentityMigration.Origin.LEGACY, storage.state.origin());
        assertSame(selected, storage.state.active());
        assertNotNull(storage.state.receipt());
        assertEquals(DeviceIdentityMigration.SCHEMA, storage.state.receipt().schema());
        assertEquals(DeviceIdentityMigration.REGISTRY_REVISION, storage.state.receipt().registryRevision());
        assertEquals(3L, storage.state.generation());
    }

    @Test public void committedReceiptDoesNotRegisterOrValidateAgainAcrossInstances() throws Exception {
        MemoryStorage storage = new MemoryStorage();
        DeviceIdentityMigration.Identity first = new DeviceIdentityMigration(storage, pending -> registration(),
                candidate -> true, () -> seed("first")).ensureIdentity(LEGACY);
        DeviceIdentityMigration.Identity next = new DeviceIdentityMigration(storage,
                pending -> { throw new AssertionError("Committed identity cannot register again"); },
                candidate -> { throw new AssertionError("Committed identity cannot validate again"); },
                () -> { throw new AssertionError("Committed identity cannot rotate its seed"); }).ensureIdentity(null);
        assertSame(first, next);
        assertEquals(3L, storage.state.generation());
    }

    @Test public void freshInstallWithoutRegistrarKeepsOnePendingSeedInsteadOfFabricatingIdentity() throws Exception {
        MemoryStorage storage = new MemoryStorage();
        AtomicInteger seeds = new AtomicInteger();
        DeviceIdentityMigration migration = new DeviceIdentityMigration(storage, null, null,
                () -> { seeds.incrementAndGet(); return seed("fresh"); });
        assertFailure("REGISTRAR_UNAVAILABLE", migration, null);
        DeviceIdentityMigration.Seed persisted = storage.state.seed();
        assertFailure("REGISTRAR_UNAVAILABLE", migration, null);
        assertEquals(1, seeds.get());
        assertSame(persisted, storage.state.seed());
        assertNull(storage.state.active());
        assertNull(storage.state.candidate());
        assertNull(storage.state.receipt());
        assertEquals(DeviceIdentityMigration.Origin.FRESH, storage.state.origin());
    }

    @Test public void failedValidationResumesThePersistedCandidateAndNeverReRegisters() throws Exception {
        MemoryStorage storage = new MemoryStorage();
        AtomicInteger registrations = new AtomicInteger();
        DeviceIdentityMigration migration = new DeviceIdentityMigration(storage,
                pending -> { registrations.incrementAndGet(); return registration(); },
                candidate -> false, () -> seed("retry"));
        assertFailure("VALIDATION_PENDING", migration, LEGACY);
        DeviceIdentityMigration.Identity candidate = storage.state.candidate();
        assertSame(LEGACY, storage.state.active());
        DeviceIdentityMigration resumed = new DeviceIdentityMigration(storage,
                pending -> { throw new AssertionError("Candidate was already registered"); },
                value -> { assertSame(candidate, value); return true; },
                () -> { throw new AssertionError("Candidate seed must not rotate"); });
        assertSame(candidate, resumed.ensureIdentity(null));
        assertEquals(1, registrations.get());
    }

    @Test public void registrationFailureRetriesTheSameDurableSeedWithoutLeakingAdapterText() throws Exception {
        MemoryStorage storage = new MemoryStorage();
        DeviceIdentityMigration.Seed seed = seed("network-failure");
        DeviceIdentityMigration migration = new DeviceIdentityMigration(storage,
                pending -> { throw new IOException("fixture-private-adapter-text"); },
                candidate -> true, () -> seed);
        assertFailure("REGISTER", migration, LEGACY);
        assertSame(LEGACY, storage.state.active());
        assertNull(storage.state.candidate());
        new DeviceIdentityMigration(storage, pending -> { assertSame(seed, pending); return registration(); },
                candidate -> true, () -> { throw new AssertionError("Retry must retain its seed"); })
                .ensureIdentity(LEGACY);
        assertEquals(DeviceIdentityMigration.Phase.COMMITTED, storage.state.phase());
    }

    @Test public void registrationRetriesUseOneSeedAndStopAfterThreeAttemptsAcrossInstances() throws Exception {
        MemoryStorage storage = new MemoryStorage();
        DeviceIdentityMigration.Seed original = seed("bounded-retry");
        AtomicInteger registrations = new AtomicInteger();
        AtomicInteger seeds = new AtomicInteger();
        for (int attempt = 0; attempt < 5; attempt++) {
            DeviceIdentityMigration migration = new DeviceIdentityMigration(storage, pending -> {
                assertSame(original, pending);
                registrations.incrementAndGet();
                throw new IOException("fixture-private-ambiguous-network-failure");
            }, candidate -> { throw new AssertionError("No response was persisted"); }, () -> {
                seeds.incrementAndGet();
                return original;
            });
            assertFailure(attempt < 3 ? "REGISTER" : "REGISTER_RETRY_EXHAUSTED", migration, LEGACY);
        }
        assertEquals(3, registrations.get());
        assertEquals(1, seeds.get());
        assertSame(original, storage.state.seed());
        assertSame(LEGACY, storage.state.active());
        assertNull(storage.state.candidate());
        assertNull(storage.state.receipt());
    }

    @Test public void invalidRegistrationDoesNotReachValidationOrReplaceLegacyIdentity() throws Exception {
        for (DeviceIdentityMigration.RegistrationResult invalid : new DeviceIdentityMigration.RegistrationResult[]{
                null, new DeviceIdentityMigration.RegistrationResult("0", "44444444"),
                new DeviceIdentityMigration.RegistrationResult("33333333", "-1"),
                new DeviceIdentityMigration.RegistrationResult("not-an-id", "44444444")}) {
            MemoryStorage storage = new MemoryStorage();
            DeviceIdentityMigration migration = new DeviceIdentityMigration(storage, pending -> invalid,
                    candidate -> { throw new AssertionError("Invalid registration must not validate"); },
                    () -> seed("invalid"));
            assertFailure("INVALID_REGISTRATION", migration, LEGACY);
            assertSame(LEGACY, storage.state.active());
            assertNull(storage.state.candidate());
        }
    }

    @Test public void pendingInstallWithoutRegistrarDoesNotConsumeRegistrationAttempts() throws Exception {
        MemoryStorage storage = new MemoryStorage();
        DeviceIdentityMigration.Seed original = seed("no-registrar");
        assertFailure("REGISTRAR_UNAVAILABLE", new DeviceIdentityMigration(storage, null, null,
                () -> original), null);
        AtomicInteger registrations = new AtomicInteger();
        for (int attempt = 0; attempt < 4; attempt++) {
            assertFailure(attempt < 3 ? "REGISTER" : "REGISTER_RETRY_EXHAUSTED",
                    new DeviceIdentityMigration(storage, pending -> {
                        assertSame(original, pending);
                        registrations.incrementAndGet();
                        throw new IOException("fixture-private-registration");
                    }, null, () -> { throw new AssertionError("Pending installation must retain its seed"); }), null);
        }
        assertEquals(3, registrations.get());
        assertNull(storage.state.active());
        assertNull(storage.state.receipt());
    }

    @Test public void invalidResponsesAreBoundedWithoutFabricatingAFreshIdentity() throws Exception {
        MemoryStorage storage = new MemoryStorage();
        AtomicInteger registrations = new AtomicInteger();
        for (int attempt = 0; attempt < 4; attempt++) {
            assertFailure(attempt < 3 ? "INVALID_REGISTRATION" : "REGISTER_RETRY_EXHAUSTED",
                    new DeviceIdentityMigration(storage, pending -> {
                        registrations.incrementAndGet();
                        return new DeviceIdentityMigration.RegistrationResult("0", "0");
                    }, candidate -> { throw new AssertionError("Invalid response cannot validate"); },
                            () -> seed("invalid-fresh")), null);
        }
        assertEquals(3, registrations.get());
        assertNull(storage.state.active());
        assertNull(storage.state.candidate());
        assertNull(storage.state.receipt());
    }

    @Test public void failedAttemptReservationCannotCallTheRegistrar() throws Exception {
        MemoryStorage storage = new MemoryStorage();
        AtomicInteger registrations = new AtomicInteger();
        DeviceIdentityMigration migration = new DeviceIdentityMigration(storage, pending -> {
            registrations.incrementAndGet();
            throw new IOException("fixture-private-registration");
        }, null, () -> seed("reservation"));
        assertFailure("REGISTER", migration, LEGACY);
        storage.failSaveAt = storage.saves + 1;
        assertFailure("STORAGE", migration, LEGACY);
        assertEquals(1, registrations.get());
        storage.failSaveAt = 0;
        assertFailure("REGISTER", migration, LEGACY);
        assertEquals(2, registrations.get());
    }

    @Test public void uncertainCandidateWritesCannotRetryRegistrationWithoutABound() throws Exception {
        MemoryStorage storage = new MemoryStorage();
        AtomicInteger registrations = new AtomicInteger();
        DeviceIdentityMigration migration = new DeviceIdentityMigration(storage, pending -> {
            registrations.incrementAndGet();
            return registration();
        }, candidate -> { throw new AssertionError("Candidate was not persisted"); }, () -> seed("candidate-write"));
        for (int attempt = 0; attempt < 3; attempt++) {
            storage.failSaveAt = storage.saves + 2;
            assertFailure("STORAGE", migration, LEGACY);
            assertSame(LEGACY, storage.state.active());
            assertNull(storage.state.candidate());
            assertNull(storage.state.receipt());
        }
        storage.failSaveAt = 0;
        assertFailure("REGISTER_RETRY_EXHAUSTED", migration, LEGACY);
        assertEquals(3, registrations.get());
    }

    @Test public void validationErrorsAndRetriesKeepTheSavedCandidate() throws Exception {
        MemoryStorage storage = new MemoryStorage();
        AtomicInteger registrations = new AtomicInteger();
        DeviceIdentityMigration migration = new DeviceIdentityMigration(storage, pending -> {
            registrations.incrementAndGet();
            return registration();
        }, candidate -> { throw new IOException("fixture-private-validation"); }, () -> seed("validation"));
        assertFailure("VALIDATE", migration, LEGACY);
        DeviceIdentityMigration.Identity saved = storage.state.candidate();
        for (int attempt = 0; attempt < 4; attempt++) {
            assertFailure("VALIDATION_PENDING", new DeviceIdentityMigration(storage,
                    pending -> { throw new AssertionError("Saved candidate cannot register again"); },
                    candidate -> { assertSame(saved, candidate); return false; }), LEGACY);
        }
        assertSame(saved, new DeviceIdentityMigration(storage, null, candidate -> true).ensureIdentity(LEGACY));
        assertEquals(1, registrations.get());
    }

    @Test public void committedWriteThatReportsFailureResumesWithoutDuplicateCallbacks() throws Exception {
        MemoryStorage storage = new MemoryStorage();
        storage.failAfterSaveAt = 3;
        assertFailure("STORAGE", new DeviceIdentityMigration(storage, pending -> registration(),
                candidate -> true, () -> seed("uncertain-commit")), LEGACY);
        assertEquals(DeviceIdentityMigration.Phase.COMMITTED, storage.state.phase());
        DeviceIdentityMigration.Identity committed = storage.state.active();
        assertSame(committed, new DeviceIdentityMigration(storage,
                pending -> { throw new AssertionError("Durable commit cannot register again"); },
                candidate -> { throw new AssertionError("Durable commit cannot validate again"); },
                () -> { throw new AssertionError("Durable commit cannot rotate its seed"); }).ensureIdentity(null));
        assertEquals(3, storage.saves);
    }

    @Test public void savedCandidateThatReportsFailureResumesWithoutRegisteringAgain() throws Exception {
        MemoryStorage storage = new MemoryStorage();
        storage.failAfterSaveAt = 2;
        AtomicInteger registrations = new AtomicInteger();
        assertFailure("STORAGE", new DeviceIdentityMigration(storage, pending -> {
            registrations.incrementAndGet();
            return registration();
        }, candidate -> { throw new AssertionError("Uncertain candidate write must stop this invocation"); },
                () -> seed("uncertain-candidate")), LEGACY);
        DeviceIdentityMigration.Identity saved = storage.state.candidate();
        assertNotNull(saved);
        assertSame(saved, new DeviceIdentityMigration(storage,
                pending -> { throw new AssertionError("Durable candidate cannot register again"); },
                candidate -> true).ensureIdentity(LEGACY));
        assertEquals(1, registrations.get());
    }

    @Test public void unavailableValidatorCannotCommitTheRegisteredCandidate() throws Exception {
        MemoryStorage storage = new MemoryStorage();
        assertFailure("VALIDATOR_UNAVAILABLE", new DeviceIdentityMigration(storage, pending -> registration(),
                null, () -> seed("no-validator")), LEGACY);
        assertEquals(DeviceIdentityMigration.Phase.REGISTERED, storage.state.phase());
        assertSame(LEGACY, storage.state.active());
        assertNotNull(storage.state.candidate());
        assertNull(storage.state.receipt());
    }

    @Test public void failureSavingCandidateOrCommitIsResumableWithoutPrematureSuccess() throws Exception {
        for (int failureAt : new int[]{1, 2, 3}) {
            MemoryStorage storage = new MemoryStorage();
            storage.failSaveAt = failureAt;
            AtomicInteger registrations = new AtomicInteger();
            DeviceIdentityMigration.Seed seed = seed("save-" + failureAt);
            DeviceIdentityMigration migration = new DeviceIdentityMigration(storage,
                    pending -> { assertSame(seed, pending); registrations.incrementAndGet(); return registration(); },
                    candidate -> true, () -> seed);
            assertFailure("STORAGE", migration, LEGACY);
            if (failureAt == 1) {
                assertNull(storage.state);
                assertEquals(0, registrations.get());
            } else {
                assertSame(LEGACY, storage.state.active());
                assertNull(storage.state.receipt());
                assertEquals(failureAt == 2 ? DeviceIdentityMigration.Phase.PENDING
                        : DeviceIdentityMigration.Phase.REGISTERED, storage.state.phase());
            }
            storage.failSaveAt = 0;
            migration.ensureIdentity(LEGACY);
            assertEquals(DeviceIdentityMigration.Phase.COMMITTED, storage.state.phase());
            assertEquals(failureAt == 2 ? 2 : 1, registrations.get());
        }
    }

    @Test public void concurrentCallersShareOneRegistrationAndOneReceipt() throws Exception {
        MemoryStorage storage = new MemoryStorage();
        AtomicInteger registrations = new AtomicInteger();
        AtomicInteger validations = new AtomicInteger();
        AtomicInteger seeds = new AtomicInteger();
        DeviceIdentityMigration migration = new DeviceIdentityMigration(storage,
                pending -> { registrations.incrementAndGet(); return registration(); },
                candidate -> { validations.incrementAndGet(); return true; },
                () -> { seeds.incrementAndGet(); return seed("parallel"); });
        ExecutorService workers = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<DeviceIdentityMigration.Identity>> pending = new ArrayList<>();
            for (int i = 0; i < 16; i++) pending.add(workers.submit(() -> { start.await(); return migration.ensureIdentity(LEGACY); }));
            start.countDown();
            DeviceIdentityMigration.Identity expected = pending.get(0).get(10, TimeUnit.SECONDS);
            for (Future<DeviceIdentityMigration.Identity> result : pending) assertSame(expected, result.get(10, TimeUnit.SECONDS));
            assertEquals(1, registrations.get());
            assertEquals(1, validations.get());
            assertEquals(1, seeds.get());
        } finally { workers.shutdownNow(); }
    }

    @Test public void reusedLegacyIdentifierCannotBeCommittedAsAnIndependentInstallation() throws Exception {
        for (DeviceIdentityMigration.RegistrationResult reused : new DeviceIdentityMigration.RegistrationResult[]{
                new DeviceIdentityMigration.RegistrationResult(LEGACY.deviceId(), "44444444"),
                new DeviceIdentityMigration.RegistrationResult("33333333", LEGACY.installId())}) {
            MemoryStorage storage = new MemoryStorage();
            assertFailure("CANDIDATE_REUSED", new DeviceIdentityMigration(storage, pending -> reused,
                    candidate -> { throw new AssertionError("Shared legacy identity cannot validate"); },
                    () -> seed("reused")), LEGACY);
            assertSame(LEGACY, storage.state.active());
            assertNull(storage.state.receipt());
        }
    }

    @Test public void adapterFailureAndLockCloseCannotLeakPrivateSuppressedText() throws Exception {
        DeviceIdentityMigration.Storage storage = new DeviceIdentityMigration.Storage() {
            @Override public DeviceIdentityMigration.Lease lock() { return () -> { throw new IOException("fixture-private-close"); }; }
            @Override public DeviceIdentityMigration.Snapshot load() { return null; }
            @Override public void save(DeviceIdentityMigration.Snapshot state) { }
        };
        assertFailure("REGISTER", new DeviceIdentityMigration(storage,
                seed -> { throw new IOException("fixture-private-register"); }, candidate -> true,
                () -> seed("private")), LEGACY);
    }

    private static void assertFailure(String code, DeviceIdentityMigration migration,
                                      DeviceIdentityMigration.Identity legacy) throws Exception {
        try {
            migration.ensureIdentity(legacy);
            fail("The migration must fail closed with " + code);
        } catch (DeviceIdentityMigration.MigrationException failure) {
            assertEquals(code, failure.code());
            assertFalse(failure.getMessage().contains("fixture-private"));
            assertNull(failure.getCause());
            assertEquals(0, failure.getSuppressed().length);
        }
    }

    private static DeviceIdentityMigration.Seed seed(String suffix) {
        return new DeviceIdentityMigration.Seed("installation-" + suffix,
                "cdid-" + suffix, "request-" + suffix);
    }

    private static DeviceIdentityMigration.RegistrationResult registration() {
        return new DeviceIdentityMigration.RegistrationResult("33333333", "44444444");
    }

    private static final class MemoryStorage implements DeviceIdentityMigration.Storage {
        private final ReentrantLock mutex = new ReentrantLock();
        private DeviceIdentityMigration.Snapshot state;
        private int saves;
        private int failSaveAt;
        private int failAfterSaveAt;

        @Override public DeviceIdentityMigration.Lease lock() {
            mutex.lock();
            return mutex::unlock;
        }

        @Override public DeviceIdentityMigration.Snapshot load() {
            return state;
        }

        @Override public void save(DeviceIdentityMigration.Snapshot snapshot) throws IOException {
            if (++saves == failSaveAt) throw new IOException("fixture-private-storage-failure");
            state = snapshot;
            if (saves == failAfterSaveAt) throw new IOException("fixture-private-post-save-failure");
        }
    }
}
