package com.gmalvestiti.minecraft.liteconfig.network;

import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import com.gmalvestiti.minecraft.liteconfig.api.ConfigHolder;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import com.gmalvestiti.minecraft.liteconfig.api.ConfigType;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import com.gmalvestiti.minecraft.liteconfig.api.LiteConfig;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import com.gmalvestiti.minecraft.liteconfig.api.SyncMode;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Config;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import com.gmalvestiti.minecraft.liteconfig.registry.ConfigRegistry;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import com.gmalvestiti.minecraft.liteconfig.support.ConfigRegistryIsolation;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import com.gmalvestiti.minecraft.liteconfig.support.TestSyncPlatform;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import org.junit.jupiter.api.Test;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import org.junit.jupiter.api.extension.ExtendWith;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import org.junit.jupiter.api.io.TempDir;

import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import java.nio.file.Path;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import java.util.ArrayList;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import java.util.List;

import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import static org.junit.jupiter.api.Assertions.assertEquals;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(ConfigRegistryIsolation.class)
class ConfigWorldSyncLifecycleTest {

    @Test
    void runtimeBindingRefreshesManifestAfterWorldActivation(@TempDir Path directory) throws Exception {
        ConfigRegistryIsolation.beforeGameStartup();
        List<Integer> manifestSizes = new ArrayList<>();
        TestSyncPlatform.setManifestScheduler(() -> manifestSizes.add(
            ServerConfigSync.beginHandshake(false).stream().mapToInt(packet -> packet.hashes().size()).sum()));

        try (ConfigHolder<FirstWorldConfig> first = TestFixtures.holder(FirstWorldConfig.class, directory)
            .identifier("mod").create();
             ConfigHolder<SecondWorldConfig> second = TestFixtures.holder(SecondWorldConfig.class, directory)
                 .identifier("mod").create()) {
            ConfigRegistry.activateWorld(directory.resolve("world"));
            assertTrue(first.isActive());
            assertTrue(second.isActive());
            assertTrue(manifestSizes.isEmpty());

            TestSyncPlatform.setServerMainThreadExecutor(Runnable::run);
            assertEquals(List.of(2), manifestSizes);

            TestSyncPlatform.clearServerMainThreadExecutor(TestSyncPlatform.serverExecutor());
            ConfigRegistry.deactivateWorld();
            assertEquals(List.of(2), manifestSizes);
            assertTrue(ServerConfigSync.beginHandshake(false).isEmpty());
        }
    }

    @Config(name = "first-world-sync", type = ConfigType.WORLD, sync = SyncMode.ENABLED)
    static class FirstWorldConfig {
        public int value = 1;
    }

    @Config(name = "second-world-sync", type = ConfigType.WORLD, sync = SyncMode.ENABLED)
    static class SecondWorldConfig {
        public int value = 2;
    }
}
