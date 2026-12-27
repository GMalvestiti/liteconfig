package com.gmalvestiti.minecraft.liteconfig.handle;

import com.gmalvestiti.minecraft.liteconfig.api.ConfigHandle;
import com.gmalvestiti.minecraft.liteconfig.api.ConfigExtension;
import com.gmalvestiti.minecraft.liteconfig.api.OperationResult;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Config;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Property;
import com.gmalvestiti.minecraft.liteconfig.api.spi.StateCloner;
import com.gmalvestiti.minecraft.liteconfig.api.spi.Violation;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.LiteConfigException;
import com.gmalvestiti.minecraft.liteconfig.support.ConfigRegistryIsolation;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(ConfigRegistryIsolation.class)
class ConfigHandleSynchronousTest {

    @Test
    void testCloningValidationHooksAndFieldListenersStayOnTheCallingGameThread(@TempDir Path tempDir) {
        ThreadBoundConfig.gameThread = Thread.currentThread();
        ThreadBoundConfig.events.clear();
        try (ConfigHandle<ThreadBoundConfig> handle =
            TestFixtures.handle(ThreadBoundConfig.class, tempDir).label("mod").create()) {
            assertTrue(ThreadBoundConfig.events.contains("validate"));
            assertTrue(ThreadBoundConfig.events.contains("before-save"));
            assertTrue(ThreadBoundConfig.events.contains("copy"));
            ThreadBoundConfig.events.clear();

            handle.updateAndSave(config -> {
                assertSame(ThreadBoundConfig.gameThread, Thread.currentThread());
                ThreadBoundConfig.events.add("mutate");
                config.value = 2;
            });
            assertTrue(ThreadBoundConfig.events.indexOf("mutate")
                < ThreadBoundConfig.events.indexOf("validate"));
            assertTrue(ThreadBoundConfig.events.indexOf("validate")
                < ThreadBoundConfig.events.indexOf("before-save"));
            assertTrue(ThreadBoundConfig.events.indexOf("before-save")
                < ThreadBoundConfig.events.indexOf("listener"));
            ThreadBoundConfig.events.clear();

            handle.load();
            assertTrue(ThreadBoundConfig.events.contains("after-load"));
            assertTrue(ThreadBoundConfig.events.contains("validate"));
            handle.save();
            assertTrue(ThreadBoundConfig.events.contains("before-save"));
        } finally {
            ThreadBoundConfig.gameThread = null;
            ThreadBoundConfig.events.clear();
        }
    }

    @Test
    void testLoadsSavesAndUpdatesBeforeReturningOnTheCallingGameThread(@TempDir Path tempDir)
        throws Exception {
        ConfigHandle<TestFixtures.ConfigWithExtension> handle = handle(tempDir);
        Thread gameThread = Thread.currentThread();

        assertTrue(handle.updateAndSave(config -> {
            assertSame(gameThread, Thread.currentThread());
            config.value = 7;
        }).accepted());
        assertEquals(7, handle.data().value);
        assertTrue(Files.readString(tempDir.resolve("with-extension.json5")).contains("\"value\": 7"));

        handle.update(config -> {
            assertSame(gameThread, Thread.currentThread());
            config.value = 42;
        });
        assertEquals(42, handle.data().value);
        handle.load();
        assertEquals(7, handle.data().value);
        handle.update(config -> config.value = 9);
        handle.save();
        assertTrue(Files.readString(tempDir.resolve("with-extension.json5")).contains("\"value\": 9"));
    }

    @Test
    void testHooksRejectNestedOperations(@TempDir Path tempDir) {
        ThreadBoundConfig.gameThread = Thread.currentThread();
        ThreadBoundConfig.events.clear();
        ThreadBoundConfig.listenerOperation = null;
        AtomicInteger rejected = new AtomicInteger();
        try (ConfigHandle<ThreadBoundConfig> handle =
            TestFixtures.handle(ThreadBoundConfig.class, tempDir).label("mod").create()) {
            ThreadBoundConfig.nestedOperation = () -> {
                LiteConfigException failure = assertThrows(LiteConfigException.class, handle::save);
                assertEquals(ConfigError.NESTED_CONFIG_OPERATION, failure.error());
                rejected.incrementAndGet();
            };

            assertTrue(handle.update(config -> config.value = 2).accepted());
            assertEquals(0, rejected.get(), "field listeners do not attempt nested operations here");
            handle.save();
            assertEquals(1, rejected.get(), "beforeSave must reject nested config operations");
            handle.load();
            assertEquals(2, rejected.get(), "afterLoad must reject nested config operations");
        } finally {
            ThreadBoundConfig.nestedOperation = null;
            ThreadBoundConfig.listenerOperation = null;
            ThreadBoundConfig.gameThread = null;
            ThreadBoundConfig.events.clear();
        }
    }

    @Test
    void testFieldListenersCanStartNestedOperationsAfterPublication(@TempDir Path tempDir) {
        ThreadBoundConfig.gameThread = Thread.currentThread();
        ThreadBoundConfig.events.clear();
        AtomicInteger listenerOperations = new AtomicInteger();
        try (ConfigHandle<ThreadBoundConfig> handle =
            TestFixtures.handle(ThreadBoundConfig.class, tempDir).label("mod").create()) {
            ThreadBoundConfig.nestedOperation = null;
            ThreadBoundConfig.listenerOperation = () -> {
                if (listenerOperations.getAndIncrement() == 0) {
                    assertTrue(handle.update(config -> config.value = 3).accepted());
                }
            };

            assertTrue(handle.update(config -> config.value = 2).accepted());

            assertEquals(2, listenerOperations.get());
            assertEquals(3, handle.data().value);
        } finally {
            ThreadBoundConfig.nestedOperation = null;
            ThreadBoundConfig.listenerOperation = null;
            ThreadBoundConfig.gameThread = null;
            ThreadBoundConfig.events.clear();
        }
    }

    @Test
    void testDistinctRegistrationsCanMutateInOneSynchronousCallingThreadFlow(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.ConfigWithExtension> first = handle(tempDir.resolve("first"));
        ConfigHandle<TestFixtures.SimpleConfig> second =
            TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir.resolve("second")).label("mod").create();
        Thread gameThread = Thread.currentThread();

        assertTrue(first.update(config -> {
            assertSame(gameThread, Thread.currentThread());
            assertTrue(second.updateAndSave(other -> {
                assertSame(gameThread, Thread.currentThread());
                other.value = 9;
            }).accepted());
            assertEquals(9, second.data().value);
            config.value = 4;
        }).accepted());

        assertEquals(4, first.data().value);
        assertEquals(9, second.data().value);
    }

    @Test
    void testClosingInsideSaveHookDefersReferencesUntilSaveCompletes(@TempDir Path tempDir)
        throws Exception {
        closeDuringHook(tempDir, true);
    }

    @Test
    void testClosingInsideLoadHookDefersReferencesUntilLoadCompletes(@TempDir Path tempDir)
        throws Exception {
        closeDuringHook(tempDir, false);
    }

    private static void closeDuringHook(Path tempDir, boolean saving) throws Exception {
        ThreadBoundConfig.gameThread = Thread.currentThread();
        ThreadBoundConfig.events.clear();
        AtomicInteger hookCalls = new AtomicInteger();
        try (ConfigHandle<ThreadBoundConfig> handle =
            TestFixtures.handle(ThreadBoundConfig.class, tempDir).label("mod").create()) {
            handle.update(config -> config.value = 7);
            ThreadBoundConfig.nestedOperation = () -> {
                ThreadBoundConfig.nestedOperation = null;
                hookCalls.incrementAndGet();
                handle.close();
                handle.close();
                assertEquals(7, handle.data().value,
                    "the in-progress operation still owns its state until it returns");
                assertEquals(ConfigError.HANDLE_CLOSED,
                    assertThrows(LiteConfigException.class, handle::metadata).error());
            };

            if (saving) {
                handle.save();
                assertTrue(Files.readString(tempDir.resolve("thread-bound.json5"))
                    .contains("\"value\": 7"));
            } else {
                handle.load();
            }

            assertEquals(1, hookCalls.get());
            ThreadBoundConfig published = handle.data();
            assertSame(published, handle.data());
            handle.close();
        } finally {
            ThreadBoundConfig.nestedOperation = null;
            ThreadBoundConfig.gameThread = null;
            ThreadBoundConfig.events.clear();
        }
    }

    @Test
    void testKeepsPublishedStateIsolatedFromCallerMutation(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.ConfigWithExtension> handle = handle(tempDir);
        TestFixtures.ConfigWithExtension copy = handle.copy();
        copy.value = 99;

        assertNotSame(handle.data(), copy);
        assertEquals(1, handle.data().value);
    }

    @Test
    void testRejectsUpdatesThatFailValidationWithoutPublishing(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.StrictUpdateConfigWithExtension> handle =
            TestFixtures.handle(TestFixtures.StrictUpdateConfigWithExtension.class, tempDir)
                .label("mod").create();

        LiteConfigException failure = assertThrows(LiteConfigException.class,
            () -> handle.update(config -> config.value = -1));

        assertEquals(ConfigError.VALIDATION_FAILED, failure.error());
        assertEquals(1, handle.data().value);
    }

    @Test
    void testReportsRejectionsAsAValueUnderFallbackPolicy(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.ConfigWithExtension> handle = handle(tempDir);

        OperationResult result = handle.updateAndSave(config -> config.value = -1);

        assertInstanceOf(OperationResult.Rejected.class, result);
        assertFalse(result.accepted());
        assertEquals(List.of("nonNegative"), result.violations().stream().map(v -> v.id()).toList());
        assertEquals(1, handle.data().value);
    }

    @Test
    void testFallsBackAndBacksUpMalformedDataOnLoad(@TempDir Path tempDir) throws Exception {
        ConfigHandle<TestFixtures.ConfigWithExtension> handle = handle(tempDir);
        Path file = tempDir.resolve("with-extension.json5");
        Files.writeString(file, "{");

        handle.load();

        assertEquals(1, handle.data().value);
        assertFalse(Files.exists(file));
        try (var entries = Files.list(tempDir)) {
            assertEquals(1, entries.filter(p -> p.getFileName().toString().contains(".corrupt-")).count());
        }
    }

    @Test
    void testThrowsOnMalformedDataUnderStrictReadPolicy(@TempDir Path tempDir) throws Exception {
        ConfigHandle<TestFixtures.StrictConfigWithExtension> handle =
            TestFixtures.handle(TestFixtures.StrictConfigWithExtension.class, tempDir)
                .label("mod").create();
        Path file = tempDir.resolve("strict-with-extension.json5");
        Files.writeString(file, "{");

        LiteConfigException failure = assertThrows(LiteConfigException.class, handle::load);

        assertEquals(ConfigError.MALFORMED_CONFIG_DATA, failure.error());
        assertTrue(Files.exists(file));
        try (var entries = Files.list(tempDir)) {
            assertEquals(0, entries.filter(p -> p.getFileName().toString().contains(".corrupt-")).count());
        }
    }

    @Test
    void testRethrowsAnErrorOnTheCallingThreadUnchangedAndRecovers(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.ConfigWithExtension> handle = handle(tempDir);
        Error raised = new Error("mutator exploded");

        Error thrown = assertThrows(Error.class, () -> handle.update(config -> {
            config.value = 4;
            throw raised;
        }));

        assertSame(raised, thrown);
        assertEquals(1, handle.data().value);
        assertTrue(handle.update(config -> config.value = 8).accepted());
        assertEquals(8, handle.data().value);
    }

    @Test
    void testCrossThreadReadsDoNotBlockAnUpdateOrObserveTheUnpublishedCandidate(@TempDir Path tempDir)
        throws Exception {
        ConfigHandle<TestFixtures.ConfigWithExtension> handle = handle(tempDir);
        CountDownLatch candidateChanged = new CountDownLatch(1);
        CountDownLatch readFinished = new CountDownLatch(1);
        AtomicReference<Throwable> readerFailure = new AtomicReference<>();
        AtomicInteger observed = new AtomicInteger();
        Thread reader = new Thread(() -> {
            try {
                assertTrue(candidateChanged.await(5, TimeUnit.SECONDS));
                observed.set(handle.data().value);
            } catch (Throwable failure) {
                readerFailure.set(failure);
            } finally {
                readFinished.countDown();
            }
        }, "config-snapshot-reader");
        reader.start();
        try {
            handle.update(config -> {
                config.value = 17;
                candidateChanged.countDown();
                try {
                    assertTrue(readFinished.await(5, TimeUnit.SECONDS),
                        "data() must not acquire the game-thread mutation lock");
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(failure);
                }
                assertEquals(1, observed.get());
            });
        } finally {
            candidateChanged.countDown();
            reader.join(5000);
        }

        assertFalse(reader.isAlive());
        if (readerFailure.get() != null) {
            throw new AssertionError(readerFailure.get());
        }
        assertEquals(17, handle.data().value);
    }

    @Test
    void testPublishesWholeSnapshotsToReadersWhileMutatingOnlyOnTheGameThread(@TempDir Path tempDir)
        throws Exception {
        ConfigHandle<TestFixtures.SimpleConfig> handle =
            TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir).label("mod").create();
        handle.update(config -> {
            config.value = 0;
            config.text = "0";
        });
        AtomicBoolean finished = new AtomicBoolean();
        AtomicReference<Throwable> readerFailure = new AtomicReference<>();
        CountDownLatch reading = new CountDownLatch(1);
        AtomicInteger finalObserved = new AtomicInteger(-1);
        Thread reader = new Thread(() -> {
            try {
                reading.countDown();
                do {
                    TestFixtures.SimpleConfig snapshot = handle.data();
                    assertEquals(Integer.toString(snapshot.value), snapshot.text);
                } while (!finished.get());
                finalObserved.set(handle.data().value);
            } catch (Throwable failure) {
                readerFailure.set(failure);
            }
        }, "config-snapshot-reader");
        reader.start();
        try {
            assertTrue(reading.await(5, TimeUnit.SECONDS));
            for (int value = 1; value <= 1000; value++) {
                int next = value;
                handle.update(config -> {
                    config.value = next;
                    config.text = Integer.toString(next);
                });
            }
        } finally {
            finished.set(true);
            reader.join(5000);
        }

        assertFalse(reader.isAlive());
        if (readerFailure.get() != null) {
            throw new AssertionError(readerFailure.get());
        }
        assertEquals(1000, finalObserved.get());
        assertEquals(1000, handle.data().value);
    }

    private static ConfigHandle<TestFixtures.ConfigWithExtension> handle(Path tempDir) {
        return TestFixtures.handle(TestFixtures.ConfigWithExtension.class, tempDir)
            .label("mod").create();
    }

    @Config(name = "thread-bound", stateCloner = ThreadBoundCloner.class)
    @SuppressWarnings({"java:S1144", "java:S1172"})
    public static class ThreadBoundConfig implements ConfigExtension {
        static Thread gameThread;
        static Runnable nestedOperation;
        static Runnable listenerOperation;
        static final List<String> events = new ArrayList<>();

        @Property(listener = "changed")
        public int value = 1;

        @Override
        public void afterLoad() {
            recordEvent("after-load");
            runNestedOperation();
        }

        @Override
        public void beforeSave() {
            recordEvent("before-save");
            runNestedOperation();
        }

        @Override
        public void validate(List<Violation> violations) {
            recordEvent("validate");
        }

        private void changed(Integer before, Integer after, boolean fromSync) {
            recordEvent("listener");
            if (listenerOperation != null) {
                listenerOperation.run();
            }
        }

        private static void runNestedOperation() {
            if (nestedOperation != null) {
                nestedOperation.run();
            }
        }

        private static void recordEvent(String event) {
            assertSame(gameThread, Thread.currentThread());
            events.add(event);
        }
    }

    public static class ThreadBoundCloner implements StateCloner<ThreadBoundConfig> {
        @Override
        public ThreadBoundConfig copy(ThreadBoundConfig source) {
            ThreadBoundConfig.recordEvent("copy");
            ThreadBoundConfig copy = new ThreadBoundConfig();
            copy.value = source.value;
            return copy;
        }
    }
}
