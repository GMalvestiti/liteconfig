package com.gmalvestiti.minecraft.liteconfig.network;

import com.gmalvestiti.minecraft.liteconfig.api.ConfigHandle;
import com.gmalvestiti.minecraft.liteconfig.api.ConfigType;
import com.gmalvestiti.minecraft.liteconfig.api.SyncMode;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Config;
import com.gmalvestiti.minecraft.liteconfig.registry.ConfigRegistry;
import com.gmalvestiti.minecraft.liteconfig.support.ConfigRegistryIsolation;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import com.gmalvestiti.minecraft.liteconfig.support.TestSyncPlatform;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(ConfigRegistryIsolation.class)
class ConfigSyncInitializationTest {

    @Test
    void startupActivatesExistingAndFutureHandles(@TempDir Path tempDir) throws Exception {
        ConfigRegistryIsolation.beforeGameStartup();
        assertFalse(ConfigSyncRegistry.runtimeAvailable());
        ConfigHandle<TestFixtures.SyncedConfig> early = handle(tempDir.resolve("early"));

        assertTrue(ServerConfigSync.beginHandshake(true).isEmpty());

        TestSyncPlatform.reset();

        assertTrue(ConfigSyncRegistry.runtimeAvailable());
        assertFalse(ServerConfigSync.beginHandshake(true).isEmpty());

        early.close();
        assertTrue(ServerConfigSync.beginHandshake(true).isEmpty());

        ConfigHandle<TestFixtures.SyncedConfig> late = handle(tempDir.resolve("late"));
        assertFalse(ServerConfigSync.beginHandshake(true).isEmpty());

        late.close();

        assertTrue(ServerConfigSync.beginHandshake(true).isEmpty());
    }

    @Test
    void closingBeforeStartupRemovesPendingSyncRegistration(@TempDir Path tempDir) throws Exception {
        ConfigRegistryIsolation.beforeGameStartup();
        ConfigHandle<TestFixtures.SyncedConfig> early = handle(tempDir);

        assertEquals(1, ConfigSyncRegistry.values().size());
        early.close();
        assertTrue(ConfigSyncRegistry.values().isEmpty());

        TestSyncPlatform.reset();

        assertTrue(ServerConfigSync.beginHandshake(true).isEmpty());
        ConfigHandle<TestFixtures.SyncedConfig> replacement = handle(tempDir);
        assertFalse(ServerConfigSync.beginHandshake(true).isEmpty());
        replacement.close();
        assertTrue(ConfigSyncRegistry.values().isEmpty());
    }

    @Test
    void initializingExistingClientAndInactiveWorldHandlesDoesNotAdvertiseThem(@TempDir Path tempDir) {
        ConfigHandle<ClientConfig> client = TestFixtures.handle(ClientConfig.class, tempDir)
            .label("mod").create();
        ConfigHandle<WorldConfig> world = TestFixtures.handle(WorldConfig.class, tempDir)
            .label("mod").create();

        assertTrue(ServerConfigSync.beginHandshake(true).isEmpty());
        assertTrue(world.path().isEmpty());
        assertFalse(world.isActive());
        ConfigRegistry.activateWorld(tempDir.resolve("world"));
        assertTrue(world.isActive());
        assertEquals(Set.of("mod:" + WorldConfig.class.getName()),
            ServerConfigSync.beginHandshake(true).getFirst().hashes().keySet());
        ConfigRegistry.deactivateWorld();
        assertTrue(ServerConfigSync.beginHandshake(true).isEmpty());
        client.close();
        world.close();
    }

    private static ConfigHandle<TestFixtures.SyncedConfig> handle(Path baseDir) {
        return TestFixtures.handle(TestFixtures.SyncedConfig.class, baseDir)
            .label("mod")
            .create();
    }

    @Config(name = "early-client", type = ConfigType.CLIENT, sync = SyncMode.ENABLED)
    public static class ClientConfig {
        public boolean enabled = true;
    }

    @Config(name = "early-world", type = ConfigType.WORLD, sync = SyncMode.ENABLED)
    public static class WorldConfig {
        public boolean enabled = true;
    }
}
