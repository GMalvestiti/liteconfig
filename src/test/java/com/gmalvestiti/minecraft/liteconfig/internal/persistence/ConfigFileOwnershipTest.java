package com.gmalvestiti.minecraft.liteconfig.internal.persistence;

import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.LiteConfigException;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ConfigFileOwnershipTest {

    @Test
    void testRejectsCaseInsensitivePathConflicts(@TempDir Path tempDir) {
        ConfigFileOwnership ownership = new ConfigFileOwnership(true);
        ownership.claim(String.class, tempDir.resolve("Example.json5"), TestFixtures.SCOPE);

        Path conflicting = tempDir.resolve("example.JSON5");

        LiteConfigException failure = assertThrows(
            LiteConfigException.class,
            () -> ownership.claim(Integer.class, conflicting, TestFixtures.SCOPE)
        );

        assertEquals(ConfigError.CONFLICTING_CONFIG_PATH, failure.error());
    }

    @Test
    void testAllowsCaseDistinctPathsOnCaseSensitiveFileSystems(@TempDir Path tempDir) {
        ConfigFileOwnership ownership = new ConfigFileOwnership(false);
        ownership.claim(String.class, tempDir.resolve("Example.json5"), TestFixtures.SCOPE);

        Path distinct = tempDir.resolve("example.JSON5");

        assertDoesNotThrow(() -> ownership.claim(Integer.class, distinct, TestFixtures.SCOPE));
    }
}
