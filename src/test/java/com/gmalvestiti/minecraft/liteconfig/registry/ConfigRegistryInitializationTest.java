package com.gmalvestiti.minecraft.liteconfig.registry;

import com.gmalvestiti.minecraft.liteconfig.api.ConfigHandle;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Config;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.LiteConfigException;
import com.gmalvestiti.minecraft.liteconfig.support.ConfigRegistryIsolation;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(ConfigRegistryIsolation.class)
class ConfigRegistryInitializationTest {
    private static Path directory;
    private static CountDownLatch initializing;
    private static CountDownLatch finishInitialization;
    private static CountDownLatch constructorsEntered;

    @Test
    void staticHandleCanInitializeItsOwnConfigBeforeRuntimeStartup(@TempDir Path tempDir) throws Exception {
        ConfigRegistryIsolation.beforeGameStartup();
        directory = tempDir;

        try (ConfigHandle<StaticFirstConfig> handle = StaticFirstConfig.HANDLE) {
            assertEquals(7, handle.data().value);
            assertSame(handle, handle(StaticFirstConfig.class));
        }
    }

    @Test
    void externalCreationSharesTheHandleCreatedByAStaticInitializer(@TempDir Path tempDir) throws Exception {
        ConfigRegistryIsolation.beforeGameStartup();
        directory = tempDir;

        try (ConfigHandle<ExternalFirstConfig> handle = handle(ExternalFirstConfig.class)) {
            assertSame(ExternalFirstConfig.HANDLE, handle);
            assertEquals(9, handle.data().value);
        }
    }

    @Test
    void failedClassInitializationDoesNotReserveARegistration(@TempDir Path tempDir) throws Exception {
        directory = tempDir;

        ExceptionInInitializerError failure = assertThrows(ExceptionInInitializerError.class,
            () -> handle(FailedConfig.class));
        assertEquals("static initialization failed", failure.getCause().getMessage());
        assertTrue(registrations().isEmpty());
    }

    @Test
    void unannotatedTypesStillReportTheMissingConfigMarker(@TempDir Path tempDir) {
        directory = tempDir;

        LiteConfigException failure = assertThrows(LiteConfigException.class, () -> handle(int.class));
        assertEquals(ConfigError.MISSING_CONFIG_MARKER, failure.error());
    }

    @Test
    void mutuallyDependentStaticHandlesFailInsteadOfDeadlocking(@TempDir Path tempDir) throws Exception {
        ConfigRegistryIsolation.beforeGameStartup();
        directory = tempDir;
        constructorsEntered = new CountDownLatch(2);
        AtomicReference<Throwable> firstFailure = new AtomicReference<>();
        AtomicReference<Throwable> secondFailure = new AtomicReference<>();
        Thread first = thread("first-static-handle", firstFailure, () -> handle(FirstDependentConfig.class));
        Thread second = thread("second-static-handle", secondFailure, () -> handle(SecondDependentConfig.class));

        first.start();
        second.start();
        first.join(5000);
        second.join(5000);

        assertFalse(first.isAlive(), "the first static handle must not deadlock");
        assertFalse(second.isAlive(), "the second static handle must not deadlock");
        assertNotNull(firstFailure.get());
        assertNotNull(secondFailure.get());
        assertTrue(isNestedCreationFailure(firstFailure.get()) || isNestedCreationFailure(secondFailure.get()));
        assertTrue(registrations().isEmpty());
    }

    @Test
    void competingStaticInitializationDoesNotDeadlockOrHoldTheRegistryLock(@TempDir Path tempDir)
        throws Exception {
        ConfigRegistryIsolation.beforeGameStartup();
        directory = tempDir;
        initializing = new CountDownLatch(1);
        finishInitialization = new CountDownLatch(1);
        AtomicReference<ConfigHandle<ConcurrentConfig>> staticHandle = new AtomicReference<>();
        AtomicReference<ConfigHandle<ConcurrentConfig>> externalHandle = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread initializer = thread("config-static-initializer", failure,
            () -> staticHandle.set(ConcurrentConfig.HANDLE));
        Thread creator = thread("config-external-creator", failure,
            () -> externalHandle.set(handle(ConcurrentConfig.class)));

        initializer.start();
        try {
            await(initializing);
            creator.start();
            assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                boolean initializingClass = false;
                while (!initializingClass && creator.isAlive()) {
                    for (StackTraceElement frame : creator.getStackTrace()) {
                        if (frame.getClassName().equals(ConfigRegistry.class.getName())
                            && frame.getMethodName().equals("loadConfigClass")) {
                            initializingClass = true;
                        }
                    }
                    if (!initializingClass) {
                        Thread.onSpinWait();
                    }
                }
                assertTrue(initializingClass);
                try (ConfigHandle<TestFixtures.SimpleConfig> unrelated = handle(TestFixtures.SimpleConfig.class)) {
                    assertEquals(1, unrelated.data().value);
                }
            });
        } finally {
            finishInitialization.countDown();
            initializer.join(5000);
            creator.join(5000);
        }

        assertFalse(initializer.isAlive(), "static handle initialization must finish");
        assertFalse(creator.isAlive(), "external creation must finish");
        assertNull(failure.get());
        assertSame(staticHandle.get(), externalHandle.get());
        assertEquals(11, externalHandle.get().data().value);
        externalHandle.get().close();
    }

    private static <T> ConfigHandle<T> handle(Class<T> type) {
        return TestFixtures.handle(type, directory).label("init-test").create();
    }

    private static Map<?, ?> registrations() throws ReflectiveOperationException {
        var registrationsField = ConfigRegistry.class.getDeclaredField("REGISTRATIONS");
        registrationsField.setAccessible(true);
        return (Map<?, ?>) registrationsField.get(null);
    }

    private static Thread thread(String name, AtomicReference<Throwable> failure, Runnable work) {
        Thread thread = new Thread(() -> {
            try {
                work.run();
            } catch (Throwable thrown) {
                failure.compareAndSet(null, thrown);
            }
        }, name);
        thread.setDaemon(true);
        return thread;
    }

    private static boolean isNestedCreationFailure(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof LiteConfigException configFailure
                && configFailure.error() == ConfigError.REENTRANT_CONFIG_REGISTRATION) {
                return true;
            }
        }
        return false;
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS), "initialization coordination timed out");
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }

    @Config(name = "static-first")
    public static class StaticFirstConfig {
        public static final ConfigHandle<StaticFirstConfig> HANDLE = handle(StaticFirstConfig.class);
        public int value = 7;
    }

    @Config(name = "external-first")
    public static class ExternalFirstConfig {
        public static final ConfigHandle<ExternalFirstConfig> HANDLE;
        static {
            HANDLE = handle(ExternalFirstConfig.class);
        }
        public int value = 9;
    }

    @Config(name = "concurrent-initialization")
    public static class ConcurrentConfig {
        public static final ConfigHandle<ConcurrentConfig> HANDLE;
        static {
            initializing.countDown();
            await(finishInitialization);
            HANDLE = handle(ConcurrentConfig.class);
        }
        public int value = 11;
    }

    @Config(name = "failed-initialization")
    public static class FailedConfig {
        private static final int INITIAL = initialValue();
        public int value = INITIAL;

        private static int initialValue() {
            throw new IllegalStateException("static initialization failed");
        }
    }

    @Config(name = "first-dependent")
    public static class FirstDependentConfig {
        public static final ConfigHandle<FirstDependentConfig> HANDLE = handle(FirstDependentConfig.class);
        public int value = 1;

        public FirstDependentConfig() {
            constructorsEntered.countDown();
            await(constructorsEntered);
            handle(SecondDependentConfig.class);
        }
    }

    @Config(name = "second-dependent")
    public static class SecondDependentConfig {
        public static final ConfigHandle<SecondDependentConfig> HANDLE = handle(SecondDependentConfig.class);
        public int value = 2;

        public SecondDependentConfig() {
            constructorsEntered.countDown();
            await(constructorsEntered);
            handle(FirstDependentConfig.class);
        }
    }
}
