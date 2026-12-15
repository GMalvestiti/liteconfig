package com.gmalvestiti.minecraft.liteconfig.handle;

import com.gmalvestiti.minecraft.liteconfig.api.ConfigHandle;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.LiteConfigException;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import com.gmalvestiti.minecraft.liteconfig.support.ConfigRegistryIsolation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(ConfigRegistryIsolation.class)
class SimpleConfigHandleTest {

    @Test
    void testSupportsTheFullLifecycleInline(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.ConfigWithExtension> handle = handle(tempDir);

        assertEquals(1, handle.data().value);

        handle.update(cfg -> cfg.value = 4);
        assertEquals(4, handle.data().value);

        handle.updateAndSave(cfg -> cfg.value = 6);
        handle.update(cfg -> cfg.value = 8);
        handle.load();

        assertEquals(6, handle.data().value);
        assertTrue(handle.data().afterLoadCalled);
    }

    @Test
    void testHandsOutAnIsolatedCopyThatCannotReachPublishedState(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.ConfigWithExtension> handle = handle(tempDir);

        TestFixtures.ConfigWithExtension copy = handle.copy();
        copy.value = 99;

        assertNotSame(handle.data(), copy);
        assertEquals(1, handle.data().value, "mutating a copy must not publish");

        handle.update(cfg -> cfg.value = 5);
        assertEquals(99, copy.value, "an existing copy must not track later updates");
    }

    @Test
    void testRejectsBlockingCallsFromInsideAMutator(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.ConfigWithExtension> handle = handle(tempDir);

        LiteConfigException failure = assertThrows(LiteConfigException.class, () ->
            handle.update(cfg -> {
                cfg.value = 2;
                handle.save();
            }));

        assertEquals(ConfigError.NESTED_CONFIG_OPERATION, failure.error());
        assertEquals(1, handle.data().value);
    }

    @Test
    void testStillEnforcesValidationOnUpdates(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.StrictUpdateConfigWithExtension> handle = strictUpdateHandle(tempDir);

        LiteConfigException failure = assertThrows(
            LiteConfigException.class,
            () -> handle.update(cfg -> cfg.value = -1)
        );

        assertEquals(ConfigError.VALIDATION_FAILED, failure.error());
        assertEquals(1, handle.data().value);
    }

    @Test
    void testFallsBackAndBacksUpMalformedDataOnLoad(@TempDir Path tempDir) throws Exception {
        ConfigHandle<TestFixtures.ConfigWithExtension> handle = handle(tempDir);
        Path file = tempDir.resolve("with-extension.json5");
        Files.writeString(file, "{");

        handle.load();

        assertEquals(1, handle.data().value);
        assertFalse(Files.exists(file), "a degraded load moves the file aside and keeps defaults in memory");
        try (var entries = Files.list(file.getParent())) {
            assertEquals(1, entries.filter(p -> p.getFileName().toString().contains(".corrupt-")).count());
        }
    }

    @Test
    void testPreservesNewerVersionBeforeSavingDefaults(@TempDir Path tempDir) throws Exception {
        String original = "{\"configVersion\":9,\"hud\":{\"scale\":7},\"profile\":\"future\"}";
        Path file = tempDir.resolve("versioned.json5");
        Files.createDirectories(file.getParent());
        Files.writeString(file, original);

        ConfigHandle<TestFixtures.VersionedConfig> handle =
            TestFixtures.handle(TestFixtures.VersionedConfig.class, tempDir)
                .label("mod")
                .create();

        assertEquals(2, handle.data().hud.scale);
        assertTrue(Files.readString(file).contains("configVersion"));
        try (var entries = Files.list(file.getParent())) {
            Path backup = entries
                .filter(path -> path.getFileName().toString().contains(".corrupt-"))
                .findFirst()
                .orElseThrow();
            assertEquals(original, Files.readString(backup));
        }
    }

    @Test
    void testThrowsOnMalformedDataUnderStrictReadPolicy(@TempDir Path tempDir) throws Exception {
        ConfigHandle<TestFixtures.StrictReadConfigWithExtension> handle = strictReadHandle(tempDir);
        Path file = tempDir.resolve("strict-read-with-extension.json5");
        Files.writeString(file, "{");

        LiteConfigException failure = assertThrows(LiteConfigException.class, handle::load);

        assertEquals(ConfigError.MALFORMED_CONFIG_DATA, failure.error());
        assertTrue(Files.exists(file));
        try (var entries = Files.list(file.getParent())) {
            assertEquals(0, entries.filter(p -> p.getFileName().toString().contains(".corrupt-")).count());
        }
    }

    private static ConfigHandle<TestFixtures.ConfigWithExtension> handle(Path tempDir) {
        return TestFixtures.handle(TestFixtures.ConfigWithExtension.class, tempDir)
            .label("mod")
            .create();
    }

    private static ConfigHandle<TestFixtures.StrictReadConfigWithExtension> strictReadHandle(Path tempDir) {
        return TestFixtures.handle(TestFixtures.StrictReadConfigWithExtension.class, tempDir)
            .label("mod")
            .create();
    }

    private static ConfigHandle<TestFixtures.StrictUpdateConfigWithExtension> strictUpdateHandle(Path tempDir) {
        return TestFixtures.handle(TestFixtures.StrictUpdateConfigWithExtension.class, tempDir)
            .label("mod")
            .create();
    }
}
