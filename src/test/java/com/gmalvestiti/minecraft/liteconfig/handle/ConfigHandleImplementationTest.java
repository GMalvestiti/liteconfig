package com.gmalvestiti.minecraft.liteconfig.handle;

import com.gmalvestiti.minecraft.liteconfig.api.ConfigHandle;
import com.gmalvestiti.minecraft.liteconfig.api.ConfigSubscription;
import com.gmalvestiti.minecraft.liteconfig.api.ConfigType;
import com.gmalvestiti.minecraft.liteconfig.api.FailurePolicy;
import com.gmalvestiti.minecraft.liteconfig.api.OperationResult;
import com.gmalvestiti.minecraft.liteconfig.api.SyncMode;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Config;
import com.gmalvestiti.minecraft.liteconfig.api.spi.Violation;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Range;
import com.gmalvestiti.minecraft.liteconfig.api.metadata.ConfigMetadata;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.LiteConfigException;
import com.gmalvestiti.minecraft.liteconfig.internal.persistence.ConfigFileOwnership;
import com.gmalvestiti.minecraft.liteconfig.support.ConfigRegistryIsolation;
import com.gmalvestiti.minecraft.liteconfig.support.RegisteredConfigs;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import com.gmalvestiti.minecraft.liteconfig.support.TestSyncPlatform;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

@ExtendWith(ConfigRegistryIsolation.class)
class ConfigHandleImplementationTest {

    @Test
    void testRegistrationReturnsItsCanonicalHandle(@TempDir Path tempDir) {
        var registration = RegisteredConfigs.create(
            TestFixtures.SimpleConfig.class, new ConfigScope("mod"), tempDir, new ConfigFileOwnership());
        try (ConfigHandle<TestFixtures.SimpleConfig> handle = registration.access()) {
            assertSame(handle, registration.access());
            handle.close();
            assertSame(handle, registration.access(), "a retired registration retains its closed handle");
            assertEquals(ConfigError.HANDLE_CLOSED,
                assertThrows(LiteConfigException.class, registration.access()::copy).error());
        }
    }

    @Test
    void testHandlesShareOneMonitorForAtomicOperations(@TempDir Path tempDir) throws Exception {
        try (ConfigHandle<TestFixtures.SimpleConfig> first =
                 TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir).label("mod").create();
             ConfigHandle<TestFixtures.SimpleConfig> second =
                 TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir).label("mod").create()) {
            assertSame(first, second);
            var state = (com.gmalvestiti.minecraft.liteconfig.internal.runtime.state.ConfigState<?>)
                field(first, "state");
            Object lock = ((com.gmalvestiti.minecraft.liteconfig.internal.runtime.state.ConfigState<?>)
                field(first, "state")).operationLock();
            assertSame(lock, ((com.gmalvestiti.minecraft.liteconfig.internal.runtime.state.ConfigState<?>)
                field(second, "state")).operationLock());

            first.update(config -> {
                assertTrue(Thread.holdsLock(lock));
                assertEquals(ConfigError.NESTED_CONFIG_OPERATION,
                    assertThrows(LiteConfigException.class, second::save).error());
                second.close();
                config.value = 7;
            });

            assertEquals(7, ((TestFixtures.SimpleConfig) state.published()).value);
            assertSame(state.published(), first.data());
            assertSame(state.published(), second.data());
            assertEquals(ConfigError.HANDLE_CLOSED,
                assertThrows(LiteConfigException.class, first::copy).error());
        }
    }

    @Test
    void testLogsCompletedLoadAndSaveOperationsOnSimpleHandle(@TempDir Path tempDir) {
        ConfigScope scope = spy(new ConfigScope("mod"));
        ConfigHandle<TestFixtures.ConfigWithExtension> handle = handle(tempDir, scope);

        assertTrue(handle.load().accepted());
        assertTrue(handle.save().accepted());

        verify(scope).logDebug("Config %s operation completed successfully", "load");
        verify(scope).logDebug("Config %s operation completed successfully", "save");
    }

    @Test
    void testDoesNotLogSuccessWhenTheWritePolicySwallowsAFailedSave(@TempDir Path tempDir) throws Exception {
        Path unusableDir = tempDir.resolve("config");
        ConfigScope scope = spy(new ConfigScope("mod"));
        try (ConfigHandle<TestFixtures.ConfigWithExtension> handle = handle(unusableDir, scope)) {
            Files.delete(handle.path().orElseThrow());
            Files.delete(unusableDir);
            Files.createFile(unusableDir);

            var result = handle.save();

            assertFalse(result.accepted());
            assertEquals(List.of("handle.write"), result.violations().stream().map(Violation::id).toList());
            verify(scope, never()).logDebug("Config %s operation completed successfully", "save");
            verify(scope).logError(contains("keeping in-memory state"), any(LiteConfigException.class));
        }
    }

    @Test
    void testFailedFallbackWriteDoesNotPublishUpdateCandidate(@TempDir Path tempDir) throws Exception {
        Path unusableDir = tempDir.resolve("config");
        Files.createFile(unusableDir);
        ConfigHandle<TestFixtures.ConfigWithExtension> handle =
            handle(unusableDir, new ConfigScope("mod"));

        var result = handle.updateAndSave(config -> config.value = 9);

        assertFalse(result.accepted());
        assertEquals("handle.write", result.violations().getFirst().id());
        assertEquals(1, handle.data().value);
    }

    @Test
    void testFallbackLoadRestoresDefaultsWithoutCompletionEvents(@TempDir Path tempDir) throws Exception {
        ConfigScope scope = spy(new ConfigScope("mod"));
        try (ConfigHandle<TestFixtures.ConfigWithExtension> handle = handle(tempDir, scope)) {
            handle.update(config -> config.value = 8);
            List<String> events = new ArrayList<>();
            handle.onLoad(config -> events.add("load"));
            handle.onUpdate(config -> events.add("update"));
            handle.onSave(config -> events.add("save"));
            Files.writeString(handle.path().orElseThrow(), "{");

            OperationResult result = handle.load();

            assertFalse(result.accepted());
            assertEquals("handle.load", result.violations().getFirst().id());
            assertEquals(1, handle.data().value);
            assertTrue(events.isEmpty());
            verify(scope, never()).logDebug("Config %s operation completed successfully", "load");
        }
    }

    @Test
    void testCreatesTheConfigFileDuringInitialization(@TempDir Path tempDir) throws Exception {
        ConfigScope scope = spy(new ConfigScope("mod"));

        handle(tempDir, scope);

        assertTrue(Files.readString(tempDir.resolve("with-extension.json5")).contains("\"value\": 1"));
    }

    @Test
    void testAdoptsAnExistingValidFileDuringInitialization(@TempDir Path tempDir) throws Exception {
        Files.createDirectories(tempDir);
        Files.writeString(tempDir.resolve("with-extension.json5"), "{\"value\":7}");
        ConfigScope scope = spy(new ConfigScope("mod"));

        ConfigHandle<TestFixtures.ConfigWithExtension> handle = handle(tempDir, scope);

        assertEquals(7, handle.data().value, "a valid file must seed the handle without calling load()");
        assertTrue(Files.readString(tempDir.resolve("with-extension.json5")).contains("\"value\": 7"),
            "adopted values must survive the write-back");
    }

    @Test
    void testBacksUpAnInvalidFileAndPersistsDefaultsDuringInitialization(@TempDir Path tempDir) throws Exception {
        Files.createDirectories(tempDir);
        Path file = tempDir.resolve("with-extension.json5");
        Files.writeString(file, "{\"value\":-5}");
        ConfigScope scope = spy(new ConfigScope("mod"));

        ConfigHandle<TestFixtures.ConfigWithExtension> handle = handle(tempDir, scope);

        assertEquals(1, handle.data().value);
        assertTrue(Files.readString(file).contains("\"value\": 1"));
        try (var entries = Files.list(tempDir)) {
            assertEquals(1, entries.filter(p -> p.getFileName().toString().contains(".corrupt-")).count());
        }
    }

    @Test
    void testPublishesTheSchemaOfTheConfigItHolds(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.ConstrainedConfig> handle =
            TestFixtures.handle(TestFixtures.ConstrainedConfig.class, tempDir)
                .label("mod")
                .create();

        ConfigMetadata metadata = handle.metadata();

        assertEquals(TestFixtures.ConstrainedConfig.class, metadata.type());
        assertEquals(1, metadata.property("hudScale").orElseThrow().constraints().min().getAsDouble());
        assertTrue(metadata.property("section.max_depth").isPresent());
    }

    @Test
    void validationPreviewsReturnPropertyPathsWithoutPublishing(@TempDir Path tempDir) {
        try (ConfigHandle<TestFixtures.ConstrainedConfig> handle =
                 TestFixtures.handle(TestFixtures.ConstrainedConfig.class, tempDir).label("mod").create()) {
            var before = handle.data();
            var invalid = handle.validate(config -> config.hudScale = 99);

            assertFalse(invalid.accepted());
            assertEquals(List.of("hudScale"),
                invalid.violations().stream().map(v -> v.path().orElseThrow()).toList());
            assertSame(before, handle.data());
            assertEquals(2, handle.data().hudScale);

            var valid = handle.validate(config -> config.hudScale = 4);
            assertTrue(valid.accepted());
            assertEquals(2, handle.data().hudScale);
        }
    }

    @Test
    void validationPreviewsReturnFailuresEvenWithStrictUpdatePolicy(@TempDir Path tempDir) {
        try (ConfigHandle<StrictValidationPreviewConfig> handle =
                 TestFixtures.handle(StrictValidationPreviewConfig.class, tempDir).label("mod").create()) {
            var result = handle.validate(config -> config.value = 9);

            assertFalse(result.accepted());
            assertEquals("value", result.violations().getFirst().path().orElseThrow());
            assertEquals(ConfigError.VALIDATION_FAILED,
                assertThrows(LiteConfigException.class, () -> handle.update(config -> config.value = 9)).error());
        }
    }

    @Test
    void testPersistsUpdateAndSaveBeforeNotifyingAndBeforeTheNextUpdate(@TempDir Path tempDir)
        throws Exception {
        ConfigHandle<TestFixtures.ConfigWithExtension> handle =
            handle(tempDir, new ConfigScope("mod"));
        Thread gameThread = Thread.currentThread();
        List<String> notifications = new ArrayList<>();
        handle.onUpdate(state -> {
            assertSame(gameThread, Thread.currentThread());
            assertEquals(state.value, handle.data().value);
            notifications.add("update-" + state.value);
        });
        handle.onSave(state -> {
            assertSame(gameThread, Thread.currentThread());
            notifications.add("save-" + state.value);
            try {
                assertTrue(Files.readString(tempDir.resolve("with-extension.json5"))
                    .contains("\"value\": " + state.value));
            } catch (java.io.IOException failure) {
                throw new AssertionError(failure);
            }
        });

        handle.updateAndSave(state -> state.value = 2);
        assertEquals(List.of("update-2", "save-2"), notifications);
        handle.update(state -> state.value = 3);

        assertEquals(List.of("update-2", "save-2", "update-3"), notifications);
        assertEquals(3, handle.data().value);
        assertTrue(Files.readString(tempDir.resolve("with-extension.json5"))
            .contains("\"value\": 2"));
    }

    @Test
    void testClosingRemovesAllSubscriptionsAndInvalidatesEveryHandle(@TempDir Path tempDir)
        throws Exception {
        try (ConfigHandle<TestFixtures.SimpleConfig> first =
                 TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir).label("mod").create();
             ConfigHandle<TestFixtures.SimpleConfig> second =
                 TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir).label("mod").create()) {
            List<String> events = new ArrayList<>();
            List<ConfigSubscription> removed = List.of(
                first.onUpdate(state -> events.add("closed-update")),
                first.onLoad(state -> events.add("closed-load")),
                first.onSave(state -> events.add("closed-save")),
                first.onUpdate(state -> events.add("closed-second-update")),
                second.onUpdate(state -> events.add("update")),
                second.onLoad(state -> events.add("load")),
                second.onSave(state -> events.add("save")));

            second.update(state -> state.value = 2);
            assertEquals(List.of("closed-update", "closed-second-update", "update"), events);
            events.clear();

            first.close();
            for (ConfigSubscription subscription : removed) {
                subscription.close();
                assertNull(field(subscription, "notifier"));
                assertNull(field(subscription, "listener"));
                assertNull(field(subscription, "listeners"));
            }

            assertEquals(ConfigError.HANDLE_CLOSED,
                assertThrows(LiteConfigException.class,
                    () -> second.update(state -> state.value = 7)).error());
            assertEquals(ConfigError.HANDLE_CLOSED,
                assertThrows(LiteConfigException.class, second::load).error());
            assertEquals(ConfigError.HANDLE_CLOSED,
                assertThrows(LiteConfigException.class, second::save).error());
            assertSame(ConfigSubscription.NONE, second.onUpdate(state -> events.add("late")));
            assertTrue(events.isEmpty());
        }
    }

    @Test
    void testClosedHandleRetainsPublishedStateAndSubscriptionDropsReferences(@TempDir Path tempDir)
        throws Exception {
        ConfigHandle<TestFixtures.ConfigWithExtension> handle =
            handle(tempDir, new ConfigScope("mod"));
        Object retainedState = field(handle, "state");
        Object published = handle.data();
        ConfigSubscription subscription = handle.onUpdate(config -> {});

        handle.close();
        handle.close();
        subscription.close();

        assertNull(field(handle, "registration"));
        assertSame(retainedState, field(handle, "state"));
        assertReleased(handle);
        assertNull(field(subscription, "notifier"));
        assertNull(field(subscription, "listener"));
        assertNull(field(subscription, "listeners"));
        assertSame(published, handle.data());
    }

    @Test
    void testClosedHandleRejectsEveryOperation(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.ConfigWithExtension> handle =
            handle(tempDir, new ConfigScope("mod"));
        handle.close();

        assertEquals(ConfigError.HANDLE_CLOSED,
            assertThrows(LiteConfigException.class, handle::metadata).error());
        assertEquals(ConfigError.HANDLE_CLOSED,
            assertThrows(LiteConfigException.class, handle::copy).error());
        assertEquals(ConfigError.HANDLE_CLOSED,
            assertThrows(LiteConfigException.class, handle::pending).error());
        assertEquals(ConfigError.HANDLE_CLOSED,
            assertThrows(LiteConfigException.class, handle::type).error());
        assertEquals(ConfigError.HANDLE_CLOSED,
            assertThrows(LiteConfigException.class, handle::isActive).error());
        assertEquals(ConfigError.HANDLE_CLOSED,
            assertThrows(LiteConfigException.class, handle::path).error());
        assertSame(ConfigSubscription.NONE, handle.onUpdate(state -> {}));
        assertSame(ConfigSubscription.NONE, handle.onLoad(state -> {}));
        assertSame(ConfigSubscription.NONE, handle.onSave(state -> {}));
        assertEquals(ConfigError.HANDLE_CLOSED,
            assertThrows(LiteConfigException.class, handle::load).error());
        assertEquals(ConfigError.HANDLE_CLOSED,
            assertThrows(LiteConfigException.class, handle::save).error());
        assertEquals(ConfigError.HANDLE_CLOSED,
            assertThrows(LiteConfigException.class, () -> handle.update(state -> {})).error());
        assertEquals(ConfigError.HANDLE_CLOSED,
            assertThrows(LiteConfigException.class, () -> handle.updateAndSave(state -> {})).error());
    }

    @Test
    void testClosingDuringAnEventSkipsLaterRegistrationEvents(@TempDir Path tempDir) {
        var registration = RegisteredConfigs.create(
            TestFixtures.ConfigWithExtension.class, new ConfigScope("mod"), tempDir, new ConfigFileOwnership());
        ConfigHandle<TestFixtures.ConfigWithExtension> handle =
            registration.access();
        List<Integer> seen = new ArrayList<>();
        handle.onUpdate(state -> {
            seen.add(state.value);
            handle.close();
        });
        handle.onUpdate(state -> {
            throw new AssertionError("An event removed by close must not run");
        });

        assertTrue(handle.update(state -> state.value = 2).accepted());

        assertEquals(List.of(2), seen);
        assertEquals(2, registration.state().published().value);
        assertSame(registration.state().published(), handle.data());
    }

    @Test
    void testCloseDropsRemoteAndPendingSnapshotsAndTheCloner(@TempDir Path tempDir) throws Exception {
        var registration = RegisteredConfigs.create(
            TestFixtures.ConfigWithExtension.class, new ConfigScope("mod"), tempDir, new ConfigFileOwnership());
        ConfigHandle<TestFixtures.ConfigWithExtension> handle = registration.access();
        var active = handle.copy();
        active.value = 2;
        var pending = handle.copy();
        pending.value = 8;
        Path pendingPath = tempDir.resolve("pending.json5");
        registration.writing(() -> registration.state().replaceRemote(active, pending, pendingPath));
        Object published = handle.data();
        assertTrue(registration.state().remoteActive());
        assertTrue(registration.state().pendingAt(pendingPath));

        handle.close();

        assertReleased(handle);
        assertSame(published, handle.data());
        assertEquals(2, handle.data().value);
    }

    @Test
    void testClosingInsideTheMutatorFinishesAcceptedWorkThenRetainsPublishedState(@TempDir Path tempDir)
        throws Exception {
        var registration = RegisteredConfigs.create(
            TestFixtures.ConfigWithExtension.class, new ConfigScope("mod"), tempDir, new ConfigFileOwnership());
        ConfigHandle<TestFixtures.ConfigWithExtension> closingHandle = registration.access();

        assertTrue(closingHandle.update(state -> {
            state.value = 8;
            closingHandle.close();
            assertEquals(1, closingHandle.data().value,
                "close during an operation must retain the current state until it finishes");
            assertEquals(ConfigError.HANDLE_CLOSED,
                assertThrows(LiteConfigException.class, closingHandle::metadata).error());
        }).accepted());

        assertNull(field(closingHandle, "registration"));
        assertReleased(closingHandle);
        assertSame(registration.state(), field(closingHandle, "state"));
        assertEquals(8, registration.state().published().value);
        assertSame(registration.state().published(), closingHandle.data());
    }

    @Test
    void testClosingDuringExternalStateWriteDefersReleaseAndSuppressesAllEvents(@TempDir Path tempDir)
        throws Exception {
        var registration = RegisteredConfigs.create(
            TestFixtures.ConfigWithExtension.class, new ConfigScope("mod"), tempDir, new ConfigFileOwnership());
        ConfigHandle<TestFixtures.ConfigWithExtension> first =
            registration.access();
        ConfigHandle<TestFixtures.ConfigWithExtension> second =
            registration.access();
        List<Integer> events = new ArrayList<>();
        ConfigSubscription token = second.onUpdate(config -> events.add(config.value));
        var state = registration.state();

        registration.writing(() -> {
            first.close();
            assertEquals(1, second.data().value, "an external write retains resources until finally");
            assertEquals(ConfigError.HANDLE_CLOSED,
                assertThrows(LiteConfigException.class, second::copy).error());
            var remote = new TestFixtures.ConfigWithExtension();
            remote.value = 9;
            state.replaceRemote(remote, null, null);
            registration.handleEvents().notifyUpdated(state.published());
            return null;
        });

        assertEquals(9, state.published().value, "accepted external writes finish after close");
        assertReleased(first);
        assertTrue(events.isEmpty());
        assertNull(field(first, "registration"));
        assertSame(state, field(second, "state"));
        assertNull(field(token, "listener"));
        assertNull(field(token, "notifier"));
        assertNull(field(token, "listeners"));
        assertSame(state.published(), second.data());
        assertEquals(ConfigError.HANDLE_CLOSED, assertThrows(LiteConfigException.class,
            () -> registration.writing(state::clearRemote)).error());
    }

    @Test
    void testRemoteEventCanCloseAnotherAliasDuringDirectStateWrite(@TempDir Path tempDir)
        throws Exception {
        var registration = RegisteredConfigs.create(
            TestFixtures.ConfigWithExtension.class, new ConfigScope("mod"), tempDir, new ConfigFileOwnership());
        ConfigHandle<TestFixtures.ConfigWithExtension> first =
            registration.access();
        ConfigHandle<TestFixtures.ConfigWithExtension> second =
            registration.access();
        var state = registration.state();
        List<Integer> events = new ArrayList<>();
        first.onUpdate(remote -> {
            events.add(remote.value);
            second.close();
            assertSame(remote, first.data(), "the writing scope retains the published snapshot");
            assertEquals(ConfigError.HANDLE_CLOSED,
                assertThrows(LiteConfigException.class, first::metadata).error());
        });
        ConfigSubscription later = second.onUpdate(remote -> events.add(-remote.value));

        registration.writing(() -> {
            var remote = new TestFixtures.ConfigWithExtension();
            remote.value = 9;
            state.replaceRemote(remote, null, null);
            registration.handleEvents().notifyUpdated(state.published());
            assertEquals(9, second.data().value);
            return null;
        });

        assertEquals(List.of(9), events);
        assertEquals(9, state.published().value);
        assertNull(field(first, "registration"));
        assertSame(state, field(second, "state"));
        assertNull(field(later, "listener"));
        assertSame(state.published(), first.data());
        assertSame(state.published(), second.data());
    }

    @Test
    void testDeferredCleanupDoesNotReplaceAnOperationError(@TempDir Path tempDir) throws Exception {
        ConfigHandle<StrictOwnershipConfig> handle =
            TestFixtures.handle(StrictOwnershipConfig.class, tempDir).label("mod").create();
        Object state = field(handle, "state");
        Error primary = new AssertionError("Mutation failed");
        IllegalStateException cleanup = new IllegalStateException("Cleanup failed");
        TestSyncPlatform.setManifestScheduler(() -> {
            throw cleanup;
        });

        assertSame(primary, assertThrows(AssertionError.class, () -> handle.update(config -> {
            handle.close();
            throw primary;
        })));

        assertArrayEquals(new Throwable[]{cleanup}, primary.getSuppressed());
        assertReleased(handle);
        assertNull(field(handle, "registration"));
        assertSame(state, field(handle, "state"));
        handle.close();
    }

    @Test
    void testDeferredCleanupDoesNotReplaceATranslatedOperationFailure(@TempDir Path tempDir)
        throws Exception {
        ConfigHandle<StrictOwnershipConfig> handle =
            TestFixtures.handle(StrictOwnershipConfig.class, tempDir).label("mod").create();
        Object state = field(handle, "state");
        IllegalArgumentException primary = new IllegalArgumentException("Mutation failed");
        IllegalStateException cleanup = new IllegalStateException("Cleanup failed");
        TestSyncPlatform.setManifestScheduler(() -> {
            throw cleanup;
        });

        LiteConfigException failure = assertThrows(LiteConfigException.class, () -> handle.update(config -> {
            handle.close();
            throw primary;
        }));

        assertSame(primary, failure.getCause());
        assertArrayEquals(new Throwable[]{cleanup}, failure.getSuppressed());
        assertReleased(handle);
        assertNull(field(handle, "registration"));
        assertSame(state, field(handle, "state"));
    }

    @Test
    void testSuccessfulOperationStillReportsDeferredCleanupFailure(@TempDir Path tempDir)
        throws Exception {
        ConfigHandle<StrictOwnershipConfig> handle =
            TestFixtures.handle(StrictOwnershipConfig.class, tempDir).label("mod").create();
        Object state = field(handle, "state");
        IllegalStateException cleanup = new IllegalStateException("Cleanup failed");
        TestSyncPlatform.setManifestScheduler(() -> {
            throw cleanup;
        });

        assertSame(cleanup, assertThrows(IllegalStateException.class, () -> handle.update(config -> {
            config.value = 7;
            handle.close();
        })));

        assertReleased(handle);
        assertNull(field(handle, "registration"));
        assertSame(state, field(handle, "state"));
    }

    @Test
    void testDeferredCleanupCannotSuppressAnErrorOntoItself(@TempDir Path tempDir) {
        ConfigHandle<StrictOwnershipConfig> handle =
            TestFixtures.handle(StrictOwnershipConfig.class, tempDir).label("mod").create();
        Error primary = new AssertionError("Shared failure");
        TestSyncPlatform.setManifestScheduler(() -> {
            throw primary;
        });

        assertSame(primary, assertThrows(AssertionError.class, () -> handle.update(config -> {
            handle.close();
            throw primary;
        })));
        assertEquals(0, primary.getSuppressed().length);
    }

    @Test
    void testPendingReturnsTheFullIsolatedRemoteSnapshot(@TempDir Path tempDir) {
        var registration = RegisteredConfigs.create(
            TestFixtures.ConfigWithExtension.class, new ConfigScope("mod"), tempDir, new ConfigFileOwnership());
        try (ConfigHandle<TestFixtures.ConfigWithExtension> handle =
                 registration.access()) {
            assertEquals(ConfigType.SERVER, handle.type());
            assertTrue(handle.isActive());
            assertTrue(handle.isWritable());
            assertEquals(tempDir.resolve("with-extension.json5").toAbsolutePath(),
                handle.path().orElseThrow());
            assertTrue(handle.pending().isEmpty());

            var active = handle.copy();
            active.value = 2;
            var desired = handle.copy();
            desired.value = 8;
            registration.state().writing(() -> registration.state().replaceRemote(active, desired, null));
            assertFalse(handle.isWritable());

            var pending = handle.pending().orElseThrow();
            assertEquals(8, pending.value);
            assertNotSame(pending, desired);
            assertNotSame(pending, handle.pending().orElseThrow());
            pending.value = 99;
            assertEquals(8, handle.pending().orElseThrow().value);
            assertEquals(2, handle.data().value);
            assertEquals(2, handle.copy().value);

            registration.state().writing(() -> registration.state().replaceRemote(active, null, null));
            assertTrue(handle.pending().isEmpty());
            assertTrue(handle.isActive());
            registration.state().writing(registration.state()::clearRemote);
            assertTrue(handle.isWritable());
            assertEquals(1, handle.data().value);
        }
    }

    @Test
    void testRemoteOwnershipRefusesLocalOperationsWithoutPublishingOrWriting(@TempDir Path tempDir)
        throws Exception {
        var registration = RegisteredConfigs.create(
            TestFixtures.ConfigWithExtension.class, new ConfigScope("mod"), tempDir, new ConfigFileOwnership());
        try (ConfigHandle<TestFixtures.ConfigWithExtension> handle =
                 registration.access()) {
            Path file = handle.path().orElseThrow();
            String persisted = Files.readString(file);
            var active = handle.copy();
            active.value = 4;
            registration.state().writing(() -> registration.state().replaceRemote(active, null, null));
            assertFalse(handle.isWritable());
            Object published = handle.data();
            List<String> events = new ArrayList<>();
            handle.onLoad(state -> events.add("load"));
            handle.onSave(state -> events.add("save"));
            handle.onUpdate(state -> events.add("update"));

            handle.load();
            handle.save();
            assertFalse(handle.update(state -> {
                throw new AssertionError("remote state cannot run a local mutator");
            }).accepted());
            assertFalse(handle.updateAndSave(state -> {
                throw new AssertionError("remote state cannot run a local mutator");
            }).accepted());

            assertSame(published, handle.data());
            assertEquals(persisted, Files.readString(file));
            assertTrue(events.isEmpty());
        }
    }

    @Test
    void testRemoteOwnershipHonorsStrictOperationPolicies(@TempDir Path tempDir) {
        var registration = RegisteredConfigs.create(
            StrictOwnershipConfig.class, new ConfigScope("mod"), tempDir, new ConfigFileOwnership());
        try (ConfigHandle<StrictOwnershipConfig> handle = registration.access()) {
            var active = handle.copy();
            registration.state().writing(() -> registration.state().replaceRemote(active, null, null));
            assertEquals(ConfigError.HANDLE_OPERATION_UNSUPPORTED,
                assertThrows(LiteConfigException.class, handle::load).error());
            assertEquals(ConfigError.HANDLE_OPERATION_UNSUPPORTED,
                assertThrows(LiteConfigException.class, handle::save).error());
            assertEquals(ConfigError.HANDLE_OPERATION_UNSUPPORTED,
                assertThrows(LiteConfigException.class, () -> handle.update(state -> state.value++)).error());
            assertEquals(ConfigError.HANDLE_OPERATION_UNSUPPORTED,
                assertThrows(LiteConfigException.class, () -> handle.updateAndSave(state -> state.value++)).error());
        }
    }

    @Test
    void testInactiveWorldOwnershipHasNoPathAndRemoteStateActivatesIt(@TempDir Path tempDir)
        throws Exception {
        var registration = RegisteredConfigs.create(
            InactiveWorldConfig.class, new ConfigScope("mod"), tempDir, new ConfigFileOwnership());
        try (ConfigHandle<InactiveWorldConfig> handle = registration.access()) {
            assertEquals(ConfigType.WORLD, handle.type());
            assertFalse(handle.isActive());
            assertFalse(handle.isWritable());
            assertTrue(handle.path().isEmpty());
            Object published = handle.data();
            assertEquals(List.of("handle.inactive"),
                handle.load().violations().stream().map(Violation::id).toList());
            assertEquals(List.of("handle.inactive"),
                handle.save().violations().stream().map(Violation::id).toList());
            assertFalse(handle.update(state -> state.value = 8).accepted());
            assertFalse(handle.updateAndSave(state -> state.value = 8).accepted());
            assertSame(published, handle.data());
            try (var files = Files.list(tempDir)) {
                assertEquals(0, files.count());
            }
            var active = handle.copy();
            active.value = 9;
            registration.state().writing(() -> registration.state().replaceRemote(active, null, null));
            assertTrue(handle.isActive());
            assertFalse(handle.isWritable());
            assertEquals(9, handle.data().value);
            assertTrue(handle.path().isEmpty());
            registration.state().writing(registration.state()::clearRemote);
            assertFalse(handle.isActive());
            assertFalse(handle.isWritable());
        }
    }

    @Test
    void testInactiveAndRemoteSaveRefusalsSelectWritePolicyNotReadOrUpdatePolicy(@TempDir Path tempDir) {
        var registration = RegisteredConfigs.create(
            StrictWorldWriteConfig.class, new ConfigScope("mod"), tempDir, new ConfigFileOwnership());
        try (ConfigHandle<StrictWorldWriteConfig> handle = registration.access()) {
            handle.load();
            assertFalse(handle.update(state -> state.value = 8).accepted());
            assertEquals(ConfigError.HANDLE_OPERATION_UNSUPPORTED,
                assertThrows(LiteConfigException.class, handle::save).error());

            var remote = handle.copy();
            remote.value = 9;
            registration.state().writing(() -> registration.state().replaceRemote(remote, null, null));
            handle.load();
            assertFalse(handle.update(state -> state.value = 8).accepted());
            assertEquals(ConfigError.HANDLE_OPERATION_UNSUPPORTED,
                assertThrows(LiteConfigException.class, handle::save).error());
            assertEquals(9, handle.data().value);
        }
    }

    @Config(name = "strict-ownership", sync = SyncMode.ENABLED, readFailurePolicy = FailurePolicy.STRICT,
        writeFailurePolicy = FailurePolicy.STRICT, updateFailurePolicy = FailurePolicy.STRICT)
    public static class StrictOwnershipConfig {
        public int value = 1;
    }

    @Config(name = "inactive", type = ConfigType.WORLD, writeFailurePolicy = FailurePolicy.FALLBACK)
    public static class InactiveWorldConfig {
        public int value = 1;
    }

    @Config(name = "strict-world-write", type = ConfigType.WORLD,
        writeFailurePolicy = FailurePolicy.STRICT)
    public static class StrictWorldWriteConfig {
        public int value = 1;
    }

    @Config(name = "strict-validation-preview", updateFailurePolicy = FailurePolicy.STRICT)
    public static class StrictValidationPreviewConfig {
        @Range(min = 1, max = 8)
        public int value = 2;
    }

    private static Object field(Object target, String name) throws ReflectiveOperationException {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        Object value = field.get(target);
        return value instanceof AtomicReference<?> reference ? reference.get() : value;
    }

    private static void assertReleased(ConfigHandle<?> handle) throws ReflectiveOperationException {
        assertNull(field(handle, "registration"));
        assertNull(field(handle, "localOperations"));
        assertNull(field(field(handle, "operationRunner"), "releaseAction"));
        Object snapshot = field(field(handle, "state"), "snapshot");
        for (String name : List.of("canonical", "local", "pending", "pendingPath", "cloner")) {
            assertNull(field(snapshot, name), name);
        }
        assertEquals(false, field(snapshot, "remote"));
        assertSame(handle.data(), field(snapshot, "published"));
    }

    private static ConfigHandle<TestFixtures.ConfigWithExtension> handle(
        Path tempDir,
        ConfigScope scope
    ) {
        return RegisteredConfigs.create(
            TestFixtures.ConfigWithExtension.class,
            scope,
            tempDir.toAbsolutePath().normalize(), new ConfigFileOwnership()).access();
    }
}
