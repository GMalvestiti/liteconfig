package com.gmalvestiti.minecraft.liteconfig.internal.runtime.validation;

import com.gmalvestiti.minecraft.liteconfig.api.ConfigHandle;
import com.gmalvestiti.minecraft.liteconfig.api.OperationResult;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Config;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Property;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.LiteConfigException;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import com.gmalvestiti.minecraft.liteconfig.support.ConfigRegistryIsolation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(ConfigRegistryIsolation.class)
class ConfigGuardRestartTest {

    @Test
    void testStagesAnUpdateThatTouchesARestartOnlyField(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.PropertyConfig> handle = handle(tempDir);

        OperationResult result = handle.update(config -> config.worldPreset = "flat");

        assertTrue(result.accepted());
        assertEquals("default", handle.data().worldPreset);
        assertEquals("flat", handle.pending().orElseThrow().worldPreset);
    }

    @Test
    void testStagesARestartOnlyFieldNestedInsideTheModel(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.PropertyConfig> handle = handle(tempDir);

        OperationResult result = handle.update(config -> config.section.experimental = true);

        assertTrue(result.accepted());
        assertFalse(handle.data().section.experimental);
        assertTrue(handle.pending().orElseThrow().section.experimental);
    }

    @Test
    void testLeavesTheRestOfTheUpdateAlone(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.PropertyConfig> handle = handle(tempDir);

        assertTrue(handle.update(config -> config.hudScale = 6).accepted());
        assertEquals(6, handle.data().hudScale);
    }

    @Test
    void testStillAcceptsTheValueTheFileSupplies(@TempDir Path tempDir) throws IOException {
        Files.createDirectories(tempDir);
        Files.writeString(tempDir.resolve("properties.json5"), "{\"worldPreset\": \"flat\"}");

        ConfigHandle<TestFixtures.PropertyConfig> handle = handle(tempDir);

        assertEquals("flat", handle.data().worldPreset,
            "a restart-only field is edited in the file, so loading it is the supported path");
    }

    @Test
    void testStagesRestartOnlyChangesUnderAStrictPolicy(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.StrictPropertyConfig> handle =
            TestFixtures.handle(TestFixtures.StrictPropertyConfig.class, tempDir)
                .label("mod")
                .create();

        assertTrue(handle.update(config -> config.worldPreset = "flat").accepted());
        assertEquals("default", handle.data().worldPreset);
        assertEquals("flat", handle.pending().orElseThrow().worldPreset);
    }

    @Test
    void testRestartTraversalStopsAtObjectCycles() {
        ConfigGuard<CyclicConfig> guard = new ConfigGuard<>(TestFixtures.model(CyclicConfig.class), null);
        CyclicConfig current = new CyclicConfig();
        CyclicConfig candidate = new CyclicConfig();

        guard.rejectRestartChanges(current, candidate);

        candidate.node.value = 2;
        LiteConfigException failure = org.junit.jupiter.api.Assertions.assertThrows(
            LiteConfigException.class,
            () -> guard.rejectRestartChanges(current, candidate));
        assertEquals(ConfigError.RESTART_FIELD_CHANGED, failure.error());
    }

    private static ConfigHandle<TestFixtures.PropertyConfig> handle(Path tempDir) {
        return TestFixtures.handle(TestFixtures.PropertyConfig.class, tempDir)
            .label("mod")
            .create();
    }

    @Config(name = "cyclic")
    static class CyclicConfig {
        CyclicNode node = new CyclicNode();

        CyclicConfig() {
            node.next = node;
        }
    }

    static class CyclicNode {
        @Property(restart = true)
        int value = 1;
        CyclicNode next;
    }
}
