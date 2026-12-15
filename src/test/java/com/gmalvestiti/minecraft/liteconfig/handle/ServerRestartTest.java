package com.gmalvestiti.minecraft.liteconfig.handle;

import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import com.gmalvestiti.minecraft.liteconfig.api.ConfigHandle;
import com.gmalvestiti.minecraft.liteconfig.api.ConfigType;
import com.gmalvestiti.minecraft.liteconfig.api.RestartSyncPolicy;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Config;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Property;
import com.gmalvestiti.minecraft.liteconfig.support.ConfigRegistryIsolation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(ConfigRegistryIsolation.class)
class ServerRestartTest {

    @Test
    void restartOnlyChangesStayPendingWhileOtherChangesBecomeActive(@TempDir Path directory) {
        try (ConfigHandle<ServerPreferences> handle = handle(directory)) {
            assertEquals(ConfigType.SERVER, handle.type());
            assertTrue(handle.update(value -> {
                value.restart = 8;
                value.immediate = 2;
            }).accepted());
            assertEquals(5, handle.data().restart);
            assertEquals(2, handle.data().immediate);
            assertEquals(8, handle.pending().orElseThrow().restart);

            assertTrue(handle.update(value -> value.immediate = 3).accepted());
            assertEquals(5, handle.data().restart);
            assertEquals(3, handle.data().immediate);
            assertEquals(8, handle.pending().orElseThrow().restart);
            assertEquals(3, handle.pending().orElseThrow().immediate);

            handle.save();
            handle.load();
            assertEquals(5, handle.data().restart);
            assertEquals(3, handle.data().immediate);
            assertEquals(8, handle.pending().orElseThrow().restart);
        }
    }

    @Test
    void updateAndSavePersistsPendingValuesForTheNextStartup(@TempDir Path directory)
        throws Exception {
        Path configFile;
        try (ConfigHandle<ServerPreferences> handle = handle(directory)) {
            configFile = handle.path().orElseThrow();
            assertTrue(handle.updateAndSave(value -> value.restart = 9).accepted());
            assertEquals(5, handle.data().restart);
            assertEquals(9, handle.pending().orElseThrow().restart);
            assertTrue(Files.readString(configFile).contains("\"restart\": 9"));
        }

        try (ConfigHandle<ServerPreferences> restarted = handle(directory)) {
            assertEquals(9, restarted.data().restart);
            assertTrue(restarted.pending().isEmpty());
        }
    }

    @Test
    void explicitReloadStagesFileEditsWithoutHotActivation(@TempDir Path directory) throws Exception {
        try (ConfigHandle<ServerPreferences> handle = handle(directory)) {
            Path file = handle.path().orElseThrow();
            Files.writeString(file, "{ restart: 9, immediate: 4 }");

            handle.load();

            assertEquals(5, handle.data().restart);
            assertEquals(4, handle.data().immediate);
            assertEquals(9, handle.pending().orElseThrow().restart);
            handle.save();
            handle.load();
            assertEquals(5, handle.data().restart);
            assertEquals(9, handle.pending().orElseThrow().restart);
        }

        try (ConfigHandle<ServerPreferences> restarted = handle(directory)) {
            assertEquals(9, restarted.data().restart);
            assertTrue(restarted.pending().isEmpty());
        }
    }

    private static ConfigHandle<ServerPreferences> handle(Path directory) {
        return TestFixtures.handle(ServerPreferences.class, directory).label("mod").create();
    }

    @Config(name = "server-preferences", type = ConfigType.SERVER,
        restartSyncPolicy = RestartSyncPolicy.DISCONNECT)
    static class ServerPreferences {
        @Property(restart = true)
        int restart = 5;
        int immediate = 1;
    }
}
