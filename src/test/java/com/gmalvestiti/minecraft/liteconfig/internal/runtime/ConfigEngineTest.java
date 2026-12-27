package com.gmalvestiti.minecraft.liteconfig.internal.runtime;

import com.gmalvestiti.minecraft.liteconfig.internal.schema.ConfigModel;
import com.gmalvestiti.minecraft.liteconfig.api.spi.StateCloner;
import com.gmalvestiti.minecraft.liteconfig.api.ConfigExtension;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.AllowedValues;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Config;
import com.gmalvestiti.minecraft.liteconfig.exception.LiteConfigException;
import com.gmalvestiti.minecraft.liteconfig.internal.value.ConfigSerialization;
import com.gmalvestiti.minecraft.liteconfig.internal.persistence.ConfigStorage;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import com.gmalvestiti.minecraft.liteconfig.internal.runtime.validation.ConfigGuard;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigEngineTest {

    @Test
    void testInitializesDefaults(@TempDir Path tempDir) {
        assertEquals(1, engine(tempDir).initialize().value);
    }

    @Test
    void testLoadsPersistedStateAndRunsAfterLoad(@TempDir Path tempDir) {
        ConfigStorage<TestFixtures.ConfigWithExtension> storage =
            TestFixtures.storage(tempDir, TestFixtures.ConfigWithExtension.class);
        TestFixtures.ConfigWithExtension stored = new TestFixtures.ConfigWithExtension();
        stored.value = 7;
        storage.write(stored);

        TestFixtures.ConfigWithExtension result = engine(tempDir).load();

        assertEquals(7, result.value);
        assertTrue(result.afterLoadCalled);
    }

    @Test
    void testReusesProvidedDefaultsWhenStorageIsEmpty(@TempDir Path tempDir) {
        ConfigEngine<TestFixtures.ConfigWithExtension> engine = engine(tempDir);
        TestFixtures.ConfigWithExtension defaults = engine.initialize();

        TestFixtures.ConfigWithExtension result = engine.loadOr(() -> defaults);

        assertSame(defaults, result);
        assertTrue(result.afterLoadCalled);
    }

    @Test
    void testSavesACopyNormalisedByBeforeSave(@TempDir Path tempDir) {
        TestFixtures.ConfigWithExtension published = new TestFixtures.ConfigWithExtension();
        published.value = 7;

        engine(tempDir).save(published);

        TestFixtures.ConfigWithExtension saved =
            TestFixtures.storage(tempDir, TestFixtures.ConfigWithExtension.class).read();
        assertEquals(7, saved.value);
        assertTrue(saved.beforeSaveCalled);
        assertFalse(published.beforeSaveCalled, "beforeSave must not touch the published state");
    }

    @Test
    void testSavesTheStateDirectlyWhenTheRootHasNoBeforeSaveHook(@TempDir Path tempDir) {
        ConfigModel<TestFixtures.SimpleConfig> model = TestFixtures.model(TestFixtures.SimpleConfig.class);
        ConfigStorage<TestFixtures.SimpleConfig> storage = TestFixtures.storage(tempDir, TestFixtures.SimpleConfig.class);
        ConfigEngine<TestFixtures.SimpleConfig> engine = new ConfigEngine<>(
            model,
            storage,
            source -> {
                throw new AssertionError("a root without beforeSave must not be copied");
            }, new ConfigGuard<>(model, null), TestFixtures.fallbackHandler(storage));
        TestFixtures.SimpleConfig published = new TestFixtures.SimpleConfig();
        published.value = 7;

        engine.save(published);

        assertEquals(7, TestFixtures.storage(tempDir, TestFixtures.SimpleConfig.class).read().value);
    }

    @Test
    void testCallsDefaultExtensionHooksHarmlessly(@TempDir Path tempDir) {
        ConfigEngine<TestFixtures.BareExtensionConfig> engine = engine(
            tempDir,
            TestFixtures.BareExtensionConfig.class,
            source -> source
        );

        assertEquals(1, engine.load().value);
        engine.save(new TestFixtures.BareExtensionConfig());
    }

    @Test
    void inheritedBeforeSaveHooksStillRunOnAnIsolatedCopy(@TempDir Path tempDir) {
        InheritedHook source = new InheritedHook();
        ConfigEngine<InheritedHook> engine = engine(tempDir, InheritedHook.class,
            value -> ConfigSerialization.copy(value, InheritedHook.class));

        engine.save(source);

        assertEquals(1, source.value);
        assertEquals(9, TestFixtures.storage(tempDir, InheritedHook.class).read().value);
    }

    @Test
    void testAttributesHookFailures(@TempDir Path tempDir) {
        ConfigEngine<TestFixtures.HookFailureConfig> engine = engine(
            tempDir,
            TestFixtures.HookFailureConfig.class,
            source -> source
        );

        assertThrows(LiteConfigException.class, engine::load);
        TestFixtures.HookFailureConfig config = new TestFixtures.HookFailureConfig();
        assertThrows(LiteConfigException.class, () -> engine.save(config));
    }

    @Test
    void testRejectsAliasedCopyBeforeSave(@TempDir Path tempDir) {
        ConfigEngine<TestFixtures.ConfigWithExtension> engine = engine(
            tempDir,
            TestFixtures.ConfigWithExtension.class,
            source -> source
        );

        TestFixtures.ConfigWithExtension config = new TestFixtures.ConfigWithExtension();

        LiteConfigException failure = assertThrows(LiteConfigException.class,
            () -> engine.save(config));

        assertEquals(com.gmalvestiti.minecraft.liteconfig.exception.ConfigError.INVALID_STATE_COPY,
            failure.error());
    }

    private ConfigEngine<TestFixtures.ConfigWithExtension> engine(Path tempDir) {
        ConfigModel<TestFixtures.ConfigWithExtension> model =
            TestFixtures.model(TestFixtures.ConfigWithExtension.class);
        ConfigStorage<TestFixtures.ConfigWithExtension> storage =
            TestFixtures.storage(tempDir, TestFixtures.ConfigWithExtension.class);
        return new ConfigEngine<>(
            model,
            storage,
            source -> {
                TestFixtures.ConfigWithExtension copy = new TestFixtures.ConfigWithExtension();
                copy.value = source.value;
                copy.afterLoadCalled = source.afterLoadCalled;
                copy.beforeSaveCalled = source.beforeSaveCalled;
                return copy;
            }, new ConfigGuard<>(model, null), TestFixtures.fallbackHandler(storage));
    }

    private <T> ConfigEngine<T> engine(Path tempDir, Class<T> type, StateCloner<T> cloner) {
        ConfigModel<T> model = TestFixtures.model(type);
        ConfigStorage<T> storage = TestFixtures.storage(tempDir, type);
        return new ConfigEngine<>(
            model, storage, cloner, new ConfigGuard<>(model, null), TestFixtures.fallbackHandler(storage));
    }

    @Test
    void normalizesBeforeSaveHookChangesWithoutTouchingTheSource(@TempDir Path directory) {
        ConfigModel<SaveChoices> model = TestFixtures.model(SaveChoices.class);
        ConfigStorage<SaveChoices> storage = TestFixtures.storage(directory, SaveChoices.class);
        ConfigEngine<SaveChoices> engine = new ConfigEngine<>(model, storage,
            source -> ConfigSerialization.copy(source, SaveChoices.class), new ConfigGuard<>(model, null),
            TestFixtures.fallbackHandler(storage));
        SaveChoices source = new SaveChoices();

        engine.save(source);

        assertEquals("mysql", source.database);
        assertEquals("sqlite", storage.read().database);
    }

    @Config(name = "save-choices")
    static class SaveChoices implements ConfigExtension {
        @AllowedValues({"mysql", "sqlite"})
        String database = "mysql";

        @Override
        public void beforeSave() {
            database = "SQLITE";
        }
    }

    @Config(name = "inherited-hook")
    static class InheritedHook extends HookOwner {}

    static class HookOwner implements ConfigExtension {
        int value = 1;

        @Override
        public void beforeSave() {
            value = 9;
        }
    }
}
