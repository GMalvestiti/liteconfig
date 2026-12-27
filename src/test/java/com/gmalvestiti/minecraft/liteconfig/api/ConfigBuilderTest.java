package com.gmalvestiti.minecraft.liteconfig.api;

import com.gmalvestiti.minecraft.liteconfig.api.annotations.Config;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.internal.persistence.ConfigPathResolver;
import com.gmalvestiti.minecraft.liteconfig.exception.LiteConfigException;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import com.gmalvestiti.minecraft.liteconfig.support.ConfigRegistryIsolation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(ConfigRegistryIsolation.class)
class ConfigBuilderTest {

    @Test
    void testResolvesDefaultConfigDirectory(@TempDir Path tempDir) {
        try (ConfigHandle<TestFixtures.SimpleConfig> handle =
                 TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir)
                     .label("mod")
                     .create()) {
            assertEquals(tempDir.resolve("simple.json5").toAbsolutePath(), handle.path().orElseThrow());
        }
    }

    @Test
    void testLabelDoesNotAffectTheServerPath(@TempDir Path tempDir) {
        try (ConfigHandle<TestFixtures.SimpleConfig> handle =
                 TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir).label("owner").create()) {
            assertEquals(ConfigType.SERVER, handle.type());
            assertTrue(handle.isActive());
            assertTrue(handle.pending().isEmpty());
            assertEquals(tempDir.resolve("simple.json5").toAbsolutePath(),
                handle.path().orElseThrow());
            assertTrue(Files.isRegularFile(handle.path().orElseThrow()));
        }
    }

    @Test
    void testLabelIsOptional(@TempDir Path tempDir) {
        try (ConfigHandle<TestFixtures.SimpleConfig> handle =
                 TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir).create()) {
            assertEquals(tempDir.resolve("simple.json5").toAbsolutePath(), handle.path().orElseThrow());
        }
    }

    @Test
    void testConfigDeclaresARelativeBaseDirectory(@TempDir Path tempDir) {
        ConfigPathResolver.useConfigDir(tempDir);

        try (ConfigHandle<RelativeBaseConfig> handle =
                 LiteConfig.handle(RelativeBaseConfig.class).create()) {
            assertEquals(tempDir.resolve("custom").toAbsolutePath().normalize(),
                handle.path().orElseThrow().getParent());
        }
    }

    @Test
    void testWorldHandleBuildsDefaultsWithoutAWorldOrInstallationFile(@TempDir Path tempDir)
        throws IOException {
        List<Integer> events = new ArrayList<>();
        try (ConfigHandle<WorldConfig> handle =
                 TestFixtures.handle(WorldConfig.class, tempDir).label("owner")
                     .onUpdate(state -> events.add(state.value))
                     .onLoad(state -> events.add(state.value))
                     .onSave(state -> events.add(state.value)).create()) {
            assertEquals(ConfigType.WORLD, handle.type());
            assertFalse(handle.isActive());
            assertEquals(7, handle.data().value);
            assertTrue(handle.path().isEmpty());
            assertTrue(handle.pending().isEmpty());
            assertFalse(handle.update(state -> state.value = 9).accepted());
            handle.load();
            handle.save();
            assertEquals(7, handle.data().value);
            assertTrue(events.isEmpty());
            try (var files = Files.list(tempDir)) {
                assertEquals(0, files.count());
            }
        }
    }

    @Test
    void testNullEventsRegisterNothingAndKeepTheBuilder(@TempDir Path tempDir) {
        ConfigBuilder<TestFixtures.SimpleConfig> builder =
            TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir).label("mod");
        assertSame(builder, builder.onUpdate(null));
        assertSame(builder, builder.onLoad(null));
        assertSame(builder, builder.onSave(null));
        try (ConfigHandle<TestFixtures.SimpleConfig> handle = builder.create()) {
            assertSame(ConfigSubscription.NONE, handle.onUpdate(null));
            assertSame(ConfigSubscription.NONE, handle.onLoad(null));
            assertSame(ConfigSubscription.NONE, handle.onSave(null));
            assertTrue(handle.updateAndSave(state -> state.value = 2).accepted());
            handle.load();
            assertEquals(2, handle.data().value);
        }
    }

    @Test
    void testDistinctBuildersReturnTheSameHandleForOneRegistration(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.SimpleConfig> first = TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir)
            .label("mod").create();
        ConfigHandle<TestFixtures.SimpleConfig> second = TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir)
            .label("mod").create();

        assertSame(first, second);
        assertTrue(first.update(config -> config.value = 42).accepted());

        assertEquals(42, second.data().value);
    }

    @Test
    void testRepeatedCreateReturnsTheSameHandleAndAppendsBuilderEvents(@TempDir Path tempDir) {
        List<String> events = new ArrayList<>();
        ConfigBuilder<TestFixtures.SimpleConfig> builder =
            TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir).label("mod")
                .onUpdate(state -> events.add("first-" + state.value));
        try (ConfigHandle<TestFixtures.SimpleConfig> first = builder.create()) {
            assertSame(first, builder.create());
            ConfigHandle<TestFixtures.SimpleConfig> later =
                TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir).label("mod")
                    .onUpdate(state -> events.add("later-" + state.value)).create();
            assertSame(first, later);

            later.update(state -> state.value = 2);

            assertEquals(List.of("first-2", "first-2", "later-2"), events);
        }
    }

    @Test
    void testSameBuilderCreatesAFreshHandleAfterClose(@TempDir Path tempDir) {
        ConfigBuilder<TestFixtures.SimpleConfig> builder =
            TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir).label("mod");
        ConfigHandle<TestFixtures.SimpleConfig> original = builder.create();
        original.update(state -> state.value = 9);
        original.close();

        try (ConfigHandle<TestFixtures.SimpleConfig> reopened = builder.create()) {
            assertNotSame(original, reopened);
            assertEquals(1, reopened.data().value);
            assertEquals(ConfigError.HANDLE_CLOSED,
                assertThrows(LiteConfigException.class, original::copy).error());
            original.close();
            assertTrue(reopened.update(state -> state.value = 7).accepted());
        }
    }

    @Test
    void testOnUpdateFiresOnAcceptedUpdateButNotOnBuildLoad(@TempDir Path tempDir) {
        List<Integer> seen = new ArrayList<>();

        ConfigHandle<TestFixtures.SimpleConfig> handle =
            TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir)
                .label("mod")
                .onUpdate(state -> {
                    throw new IllegalStateException("a broken listener must not stop the others");
                })
                .onUpdate(state -> seen.add(state.value))
                .create();

        assertTrue(seen.isEmpty(), "building a handle is not a change");

        handle.updateAndSave(config -> config.value = 5);
        handle.load();

        assertEquals(List.of(5), seen);
    }

    @Test
    void testOnLoadFiresAfterSuccessfulLoadOnly(@TempDir Path tempDir) {
        List<Integer> seen = new ArrayList<>();

        ConfigHandle<TestFixtures.SimpleConfig> handle =
            TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir)
                .label("mod")
                .onLoad(state -> seen.add(state.value))
                .create();

        assertTrue(seen.isEmpty(), "build-time load must not fire onLoad");

        handle.update(config -> config.value = 7);
        handle.load();

        assertEquals(List.of(1), seen, "onLoad fires once, with the value read from disk");
    }

    @Test
    void testOnSaveFiresAfterEveryPersistOperation(@TempDir Path tempDir) {
        List<Integer> seen = new ArrayList<>();

        ConfigHandle<TestFixtures.SimpleConfig> handle =
            TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir)
                .label("mod")
                .onSave(state -> seen.add(state.value))
                .create();

        handle.update(config -> config.value = 3);
        handle.save();
        handle.updateAndSave(config -> config.value = 9);

        assertEquals(List.of(3, 9), seen);
    }

    @Test
    void testRegistersListenersAfterHandleCreation(@TempDir Path tempDir) {
        List<Integer> updates = new ArrayList<>();
        List<Integer> loads   = new ArrayList<>();
        List<Integer> saves   = new ArrayList<>();

        ConfigHandle<TestFixtures.SimpleConfig> handle =
            TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir)
                .label("mod")
                .create();

        handle.onUpdate(state -> updates.add(state.value));
        handle.onLoad(state -> loads.add(state.value));
        handle.onSave(state -> saves.add(state.value));

        handle.updateAndSave(config -> config.value = 6);
        handle.load();

        assertEquals(List.of(6), updates);
        assertEquals(List.of(6), loads, "load re-reads the file written by updateAndSave");
        assertEquals(List.of(6), saves);
    }

    @Test
    void testRemovesSubscriptionsIndependently(@TempDir Path tempDir) {
        List<Integer> updates = new ArrayList<>();
        ConfigHandle<TestFixtures.SimpleConfig> handle =
            TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir)
                .label("mod")
                .create();
        ConfigSubscription explicit = handle.onUpdate(
            state -> updates.add(state.value));
        ConfigSubscription second = handle.onUpdate(
            state -> updates.add(state.value * 10));

        handle.update(state -> state.value = 2);
        explicit.close();
        explicit.close();
        handle.update(state -> state.value = 3);
        second.close();
        handle.update(state -> state.value = 4);

        assertEquals(List.of(2, 20, 30), updates);
    }

    @Test
    void testClosingHandleRemovesAllListeners(@TempDir Path tempDir) {
        List<Integer> updates = new ArrayList<>();
        ConfigHandle<TestFixtures.SimpleConfig> handle =
            TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir)
                .label("mod")
                .onUpdate(state -> updates.add(state.value))
                .create();

        TestFixtures.SimpleConfig published = handle.data();
        handle.close();
        assertSame(published, handle.data());
        assertEquals(ConfigError.HANDLE_CLOSED,
            assertThrows(LiteConfigException.class, handle::metadata).error());

        LiteConfigException failure = assertThrows(
            LiteConfigException.class,
            () -> handle.update(state -> state.value = 2));

        assertTrue(updates.isEmpty());
        assertEquals(ConfigError.HANDLE_CLOSED, failure.error());
    }

    @Test
    void testEventsRunOnceSynchronouslyOnTheCaller(@TempDir Path tempDir) {
        List<Integer> updates = new ArrayList<>();
        Thread caller = Thread.currentThread();
        try (ConfigHandle<TestFixtures.SimpleConfig> handle =
                 TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir)
                     .label("mod")
                     .onUpdate(state -> {
                         assertEquals(caller, Thread.currentThread());
                         updates.add(state.value);
                     }).create()) {
            handle.update(state -> state.value = 2);
            assertEquals(List.of(2), updates);
        }
    }

    @Test
    void testEventsReceiveIsolatedPublishedSnapshots(@TempDir Path tempDir) {
        List<TestFixtures.SimpleConfig> updates = new ArrayList<>();
        try (ConfigHandle<TestFixtures.SimpleConfig> handle =
                 TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir)
                     .label("mod")
                     .onUpdate(updates::add).create()) {

            handle.update(state -> state.value = 2);
            handle.update(state -> state.value = 3);

            assertEquals(3, handle.data().value);
            assertEquals(List.of(2, 3), updates.stream().map(state -> state.value).toList());
            updates.getFirst().value = 99;
            assertEquals(3, handle.copy().value, "an old published view cannot mutate canonical state");
        }
    }

    @Test
    void testSynchronousEventsCanStartNestedOperationsAfterPublication(@TempDir Path tempDir) {
        try (ConfigHandle<TestFixtures.SimpleConfig> handle =
                 TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir).label("mod").create()) {
            List<Integer> events = new ArrayList<>();
            handle.onUpdate(state -> {
                assertSame(state, handle.data());
                events.add(state.value);
                if (state.value == 4) {
                    assertTrue(handle.update(next -> next.value = 99).accepted());
                }
            });
            assertTrue(handle.update(state -> state.value = 4).accepted());
            assertEquals(99, handle.data().value);
            assertEquals(List.of(4, 99), events);
        }
    }

    @Test
    void testClosingHandleRemovesEventsFromASharedRegistration(@TempDir Path tempDir) {
        List<Integer> updates = new ArrayList<>();
        ConfigHandle<TestFixtures.SimpleConfig> handle =
            TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir)
                .label("mod")
                .onUpdate(state -> updates.add(state.value)).create();
        try (ConfigHandle<TestFixtures.SimpleConfig> other =
                 TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir).label("mod").create()) {
            handle.update(state -> state.value = 2);
            handle.close();
            assertEquals(ConfigError.HANDLE_CLOSED,
                assertThrows(LiteConfigException.class,
                    () -> other.update(state -> state.value = 3)).error());
            assertSame(ConfigSubscription.NONE, other.onUpdate(state -> updates.add(state.value)));
            assertEquals(List.of(2), updates);
        } finally {
            handle.close();
        }
    }

    @Test
    void testDoesNotNotifyListenersWhenALoadFallsBackToDefaults(@TempDir Path tempDir) throws IOException {
        List<Integer> seen = new ArrayList<>();

        ConfigHandle<TestFixtures.SimpleConfig> handle =
            TestFixtures.handle(TestFixtures.SimpleConfig.class, tempDir)
                .label("mod")
                .onLoad(state -> seen.add(state.value))
                .create();

        Files.writeString(tempDir.resolve("simple.json5"), "{ not a config");
        handle.load();

        assertTrue(seen.isEmpty(), "a swallowed failure is not a change worth announcing");
    }

    @Test
    void testDoesNotNotifyListenersWhenAnUpdateIsRejected(@TempDir Path tempDir) {
        List<Integer> seen = new ArrayList<>();

        ConfigHandle<TestFixtures.ConfigWithExtension> handle =
            TestFixtures.handle(TestFixtures.ConfigWithExtension.class, tempDir)
                .label("mod")
                .onUpdate(state -> seen.add(state.value))
                .create();

        assertFalse(handle.update(config -> config.value = -1).accepted());
        assertTrue(seen.isEmpty());
    }

    @Test
    void testRunsTheConfigsOwnMigrationsWhenTheHandleLoads(@TempDir Path tempDir) throws IOException {
        Files.createDirectories(tempDir);
        Files.writeString(tempDir.resolve("versioned.json5"), "{\"hudScale\":7}");

        ConfigHandle<TestFixtures.VersionedConfig> handle =
            TestFixtures.handle(TestFixtures.VersionedConfig.class, tempDir)
                .label("mod")
                .create();

        assertEquals(7, handle.data().hud.scale);
        assertEquals("default", handle.data().profile);
    }

    @Test
    void testRejectsAConfigWithBrokenMigrationDeclarations(@TempDir Path tempDir) {
        ConfigBuilder<TestFixtures.InstanceMigrationConfig> builder =
            TestFixtures.handle(TestFixtures.InstanceMigrationConfig.class, tempDir)
                .label("mod");

        assertThrows(LiteConfigException.class, builder::create);
    }

    @Test
    void testRejectsMissingArgumentsAndInvalidPath() {
        assertThrows(LiteConfigException.class, () -> LiteConfig.handle(null));
        ConfigBuilder<InvalidBaseConfig> invalidBase = LiteConfig.handle(InvalidBaseConfig.class);
        assertThrows(LiteConfigException.class, invalidBase::create);
        ConfigBuilder<TestFixtures.SimpleConfig> invalidLabel =
            LiteConfig.handle(TestFixtures.SimpleConfig.class).label(" ");
        assertThrows(LiteConfigException.class, invalidLabel::create);
        ConfigBuilder<TestFixtures.SimpleConfig> nullLabel =
            LiteConfig.handle(TestFixtures.SimpleConfig.class).label(null);
        assertThrows(LiteConfigException.class, nullLabel::create);
    }

    @Config(name = "relative", baseDir = "custom")
    public static class RelativeBaseConfig {
        public int value = 1;
    }

    @Config(name = "invalid", baseDir = "bad\u0000path")
    public static class InvalidBaseConfig {
        public int value = 1;
    }

    @Config(name = "world", type = ConfigType.WORLD)
    public static class WorldConfig {
        public int value = 7;
    }
}
