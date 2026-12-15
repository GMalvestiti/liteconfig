package com.gmalvestiti.minecraft.liteconfig.registry;

import com.gmalvestiti.minecraft.liteconfig.api.ConfigHandle;
import com.gmalvestiti.minecraft.liteconfig.api.ConfigExtension;
import com.gmalvestiti.minecraft.liteconfig.api.FailurePolicy;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Config;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;
import com.gmalvestiti.minecraft.liteconfig.exception.LiteConfigException;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import com.gmalvestiti.minecraft.liteconfig.support.ConfigRegistryIsolation;
import com.gmalvestiti.minecraft.liteconfig.support.TestSyncPlatform;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.nio.file.Files;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertNotSame;

@ExtendWith(ConfigRegistryIsolation.class)
class ConfigRegistryTest {

    @AfterEach
    void resetInitialization() {
        InitializingConfig.onLoad = () -> {};
    }

    @Test
    void testSameConfigClassKeepsIndependentStateAcrossDirectories(@TempDir Path tempDir) {
        Path other = tempDir.resolve("other");

        ConfigHandle<TestFixtures.SimpleConfig> here = handle(tempDir);
        ConfigHandle<TestFixtures.SimpleConfig> there = handle(other);

        assertNotSame(here, there);
        here.update(config -> config.value = 42);

        assertEquals(42, here.data().value);
        assertEquals(1, there.data().value);
    }

    @Test
    void testRegistersAConfigOnlyOnce(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.SimpleConfig> first = handle(tempDir);
        ConfigHandle<TestFixtures.SimpleConfig> second = handle(tempDir);

        assertSame(first, second);
        first.update(config -> config.value = 42);
        assertEquals(42, second.data().value);
    }

    @Config(name = "concurrent-registration")
    public static class ConcurrentRegistrationConfig implements ConfigExtension {
        static final AtomicInteger loads = new AtomicInteger();
        static CountDownLatch loading;
        static CountDownLatch finishLoading;
        public int value = 1;

        @Override
        public void afterLoad() {
            loads.incrementAndGet();
            loading.countDown();
            try {
                if (!finishLoading.await(5, TimeUnit.SECONDS)) {
                    throw new AssertionError("Registration did not finish");
                }
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                throw new AssertionError(failure);
            }
        }
    }

    @Test
    void testConcurrentCreationSharesOneRegistrationClosedByEitherHandle(@TempDir Path tempDir) throws Exception {
        ConcurrentRegistrationConfig.loads.set(0);
        ConcurrentRegistrationConfig.loading = new CountDownLatch(1);
        ConcurrentRegistrationConfig.finishLoading = new CountDownLatch(1);
        AtomicReference<ConfigHandle<ConcurrentRegistrationConfig>> first = new AtomicReference<>();
        AtomicReference<ConfigHandle<ConcurrentRegistrationConfig>> second = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch secondStarted = new CountDownLatch(1);
        Thread firstThread = new Thread(() -> {
            try {
                first.set(TestFixtures.handle(ConcurrentRegistrationConfig.class, tempDir)
                    .label("mod").create());
            } catch (Throwable caught) {
                failure.compareAndSet(null, caught);
            }
        }, "first-registration");
        Thread secondThread = new Thread(() -> {
            secondStarted.countDown();
            try {
                second.set(TestFixtures.handle(ConcurrentRegistrationConfig.class, tempDir)
                    .label("mod").create());
            } catch (Throwable caught) {
                failure.compareAndSet(null, caught);
            }
        }, "second-registration");
        firstThread.setDaemon(true);
        secondThread.setDaemon(true);
        try {
            firstThread.start();
            assertTrue(ConcurrentRegistrationConfig.loading.await(5, TimeUnit.SECONDS));
            secondThread.start();
            assertTrue(secondStarted.await(5, TimeUnit.SECONDS));
            ConcurrentRegistrationConfig.finishLoading.countDown();
            firstThread.join(5000);
            secondThread.join(5000);
            assertTrue(!firstThread.isAlive() && !secondThread.isAlive());
            assertNull(failure.get());
            assertEquals(1, ConcurrentRegistrationConfig.loads.get());
            assertSame(first.get(), second.get());
            assertSame(first.get().data(), second.get().data());

            first.get().close();
            assertEquals(ConfigError.HANDLE_CLOSED,
                assertThrows(LiteConfigException.class, second.get()::copy).error());
            second.get().close();
            assertTrue(registrations().isEmpty());
        } finally {
            ConcurrentRegistrationConfig.finishLoading.countDown();
            firstThread.interrupt();
            secondThread.interrupt();
            firstThread.join(5000);
            secondThread.join(5000);
            if (first.get() != null) {
                first.get().close();
            }
            if (second.get() != null) {
                second.get().close();
            }
        }
    }

    @Test
    void testClosingEitherHandleReleasesTheRegistration(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.SimpleConfig> first = handle(tempDir);
        ConfigHandle<TestFixtures.SimpleConfig> second = handle(tempDir);
        first.update(config -> config.value = 42);

        first.close();
        assertEquals(ConfigError.HANDLE_CLOSED,
            assertThrows(LiteConfigException.class, second::copy).error());
        second.close();

        ConfigHandle<TestFixtures.SimpleConfig> reopened = handle(tempDir);
        assertNotSame(first, reopened);
        assertNotSame(second, reopened);
        assertEquals(1, reopened.data().value);
        second.close();
        assertTrue(reopened.update(state -> state.value = 7).accepted(),
            "an old closed handle must not release a replacement registration");
        reopened.close();
    }

    @Test
    void testSharedCloseClearsRegistriesButPreservesSavedFile(@TempDir Path tempDir) throws Exception {
        ConfigHandle<TestFixtures.SimpleConfig> first = handle(tempDir);
        ConfigHandle<TestFixtures.SimpleConfig> second = handle(tempDir);
        first.updateAndSave(state -> state.value = 17);

        first.close();
        assertEquals(ConfigError.HANDLE_CLOSED,
            assertThrows(LiteConfigException.class, second::copy).error());
        second.close();
        second.close();

        assertTrue(registrations().isEmpty());
        assertTrue(fileOwners().isEmpty());
        assertTrue(Files.exists(tempDir.resolve("simple.json5")));
        try (ConfigHandle<TestFixtures.SimpleConfig> reopened = handle(tempDir)) {
            assertEquals(17, reopened.data().value);
        }
    }

    @Test
    void testReleaseFailureStillDropsHandleAndFileOwnership(@TempDir Path tempDir) throws Exception {
        RuntimeException raised = new IllegalStateException("manifest refresh failed");
        ConfigHandle<TestFixtures.SyncedConfig> handle = TestFixtures.handle(TestFixtures.SyncedConfig.class, tempDir)
            .label("mod").create();
        TestFixtures.SyncedConfig published = handle.data();
        TestSyncPlatform.setManifestScheduler(() -> { throw raised; });

        assertSame(raised, assertThrows(IllegalStateException.class, handle::close));
        assertTrue(registrations().isEmpty());
        assertEquals(ConfigError.HANDLE_CLOSED,
            assertThrows(LiteConfigException.class, handle::metadata).error());
        assertSame(published, handle.data());

        TestSyncPlatform.setManifestScheduler(() -> {});
        try (ConfigHandle<ReplacementConfig> replacement = TestFixtures.handle(ReplacementConfig.class, tempDir)
            .label("mod").create()) {
            assertEquals(1, replacement.data().value);
        }
    }

    @Test
    void testFinalCloseReleasesImmediatelyOnTheCallingGameThread(@TempDir Path tempDir) throws Exception {
        Thread gameThread = Thread.currentThread();
        AtomicInteger releases = new AtomicInteger();
        ConfigHandle<TestFixtures.SyncedConfig> handle = TestFixtures.handle(TestFixtures.SyncedConfig.class, tempDir)
            .label("mod").create();
        TestSyncPlatform.setManifestScheduler(() -> {
            assertSame(gameThread, Thread.currentThread());
            releases.incrementAndGet();
        });
        TestFixtures.SyncedConfig published = handle.data();

        handle.close();

        assertEquals(1, releases.get());
        assertTrue(registrations().isEmpty());
        assertTrue(fileOwners().isEmpty());
        assertSame(published, handle.data());
    }

    private static Map<?, ?> registrations() throws ReflectiveOperationException {
        return (Map<?, ?>) field(ConfigRegistry.class, null, "REGISTRATIONS");
    }

    private static Map<?, ?> fileOwners() throws ReflectiveOperationException {
        Object ownership = field(ConfigRegistry.class, null, "OWNERSHIP");
        return (Map<?, ?>) field(ownership.getClass(), ownership, "owners");
    }

    private static Object field(Class<?> type, Object target, String name) throws ReflectiveOperationException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    @Config(name = "simple")
    public static class ReplacementConfig {
        public int value = 1;
    }

    @Test
    void testLoadHookCanRegisterAnotherConfig(@TempDir Path tempDir) {
        InitializingConfig.onLoad = () -> assertNotNull(register(
            TestFixtures.SimpleConfig.class, "mod", tempDir));
        RegisteredConfig<InitializingConfig> registration =
            register(InitializingConfig.class, "mod", tempDir);

        assertNotNull(registration);
    }

    @Test
    void testRejectsRecursiveRegistrationOfTheSameConfig(@TempDir Path tempDir) {
        InitializingConfig.onLoad = () -> register(
            InitializingConfig.class, "mod", tempDir);
        LiteConfigException failure = assertThrows(
            LiteConfigException.class,
            () -> register(InitializingConfig.class, "mod", tempDir)
        );

        assertEquals(ConfigError.REENTRANT_CONFIG_REGISTRATION, failure.error());
    }

    @Test
    void testLoadHookCanAcquireAnInitializedConfig(@TempDir Path tempDir) {
        RegisteredConfig<TestFixtures.SimpleConfig> existing =
            register(TestFixtures.SimpleConfig.class, "mod", tempDir);

        InitializingConfig.onLoad = () -> assertSame(existing,
            register(TestFixtures.SimpleConfig.class, "mod", tempDir));
        RegisteredConfig<InitializingConfig> created =
            register(InitializingConfig.class, "mod", tempDir);

        ConfigRegistry.release(created);
        ConfigRegistry.release(existing);
    }

    private static ConfigHandle<TestFixtures.SimpleConfig> handle(Path baseDirectory) {
        return TestFixtures.handle(TestFixtures.SimpleConfig.class, baseDirectory)
            .label("mod")
            .create();
    }

    private static <T> RegisteredConfig<T> register(Class<T> type, String label, Path baseDirectory) {
        return ConfigRegistry.register(type, new ConfigScope(label), baseDirectory);
    }

    @Config(name = "initializing", readFailurePolicy = FailurePolicy.STRICT)
    public static class InitializingConfig implements ConfigExtension {
        static Runnable onLoad = () -> {};
        public int value = 1;

        @Override
        public void afterLoad() {
            onLoad.run();
        }
    }
}
