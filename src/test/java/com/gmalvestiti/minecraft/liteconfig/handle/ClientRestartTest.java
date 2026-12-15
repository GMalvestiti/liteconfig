package com.gmalvestiti.minecraft.liteconfig.handle;

import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import com.gmalvestiti.minecraft.liteconfig.api.ConfigHandle;
import com.gmalvestiti.minecraft.liteconfig.api.ConfigExtension;
import com.gmalvestiti.minecraft.liteconfig.api.ConfigType;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Config;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Property;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Range;
import com.gmalvestiti.minecraft.liteconfig.api.spi.Violation;
import com.gmalvestiti.minecraft.liteconfig.platform.Platform;
import com.gmalvestiti.minecraft.liteconfig.support.ConfigRegistryIsolation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mockStatic;

@ExtendWith(ConfigRegistryIsolation.class)
class ClientRestartTest {
    @Test
    void updatesStageRestartValuesAndPreserveThemAcrossLaterEditsAndSaves(@TempDir Path directory)
        throws Exception {
        try (var platform = mockStatic(Platform.class)) {
            platform.when(Platform::getConfigDir).thenReturn(directory.toAbsolutePath().normalize());
            platform.when(Platform::isClient).thenReturn(true);
            try (ConfigHandle<Preferences> handle = handle(directory)) {
                Preferences before = handle.data();
                String original = Files.readString(handle.path().orElseThrow());
                assertTrue(handle.update(value -> {
                    value.restart = 8;
                    value.immediate = 2;
                }).accepted());
                assertEquals(5, handle.data().restart);
                assertEquals(2, handle.data().immediate);
                assertEquals(8, handle.pending().orElseThrow().restart);
                assertEquals(original, Files.readString(handle.path().orElseThrow()));
                handle.pending().orElseThrow().restart = 99;
                assertEquals(8, handle.pending().orElseThrow().restart);
                handle.load();
                assertEquals(5, handle.data().restart);
                assertEquals(8, handle.pending().orElseThrow().restart);
                assertTrue(handle.update(value -> value.immediate = 3).accepted());
                assertEquals(8, handle.pending().orElseThrow().restart);
                assertEquals(3, handle.pending().orElseThrow().immediate);
                handle.save();
                assertTrue(Files.readString(handle.path().orElseThrow()).contains("\"restart\": 8"));
                handle.load();
                assertEquals(5, handle.data().restart);
                assertEquals(8, handle.pending().orElseThrow().restart);
                assertEquals(5, before.restart);
                assertEquals(1, before.immediate);
            }
            try (ConfigHandle<Preferences> restarted = handle(directory)) {
                assertEquals(8, restarted.data().restart);
                assertEquals(3, restarted.data().immediate);
                assertTrue(restarted.pending().isEmpty());
            }
        }
    }

    @Test
    void updateAndSavePersistsDesiredValuesButEventsSeeActiveValues(@TempDir Path directory)
        throws Exception {
        try (var platform = mockStatic(Platform.class)) {
            platform.when(Platform::getConfigDir).thenReturn(directory.toAbsolutePath().normalize());
            platform.when(Platform::isClient).thenReturn(true);
            try (ConfigHandle<Preferences> handle = handle(directory)) {
                handle.onUpdate(value -> assertEquals(5, value.restart));
                handle.onSave(value -> assertEquals(5, value.restart));
                assertTrue(handle.updateAndSave(value -> value.restart = 9).accepted());
                assertEquals(5, handle.copy().restart);
                assertEquals(9, handle.pending().orElseThrow().restart);
                assertTrue(Files.readString(handle.path().orElseThrow()).contains("\"restart\": 9"));
                assertTrue(handle.updateAndSave(value -> value.restart = 5).accepted());
                assertTrue(handle.pending().isEmpty());
                assertTrue(Files.readString(handle.path().orElseThrow()).contains("\"restart\": 5"));
            }
        }
    }

    @Test
    void invalidOrFailedWritesDoNotReplaceActiveOrPendingState(@TempDir Path directory)
        throws Exception {
        try (var platform = mockStatic(Platform.class)) {
            platform.when(Platform::getConfigDir).thenReturn(directory.toAbsolutePath().normalize());
            platform.when(Platform::isClient).thenReturn(true);
            try (ConfigHandle<Preferences> handle = handle(directory)) {
                assertTrue(handle.update(value -> value.restart = 8).accepted());
                assertFalse(handle.update(value -> value.restart = -1).accepted());
                assertEquals(8, handle.pending().orElseThrow().restart);
                Path file = handle.path().orElseThrow();
                Files.delete(file);
                Files.createDirectory(file);
                Files.writeString(file.resolve("blocked"), "block replacement");
                assertFalse(handle.updateAndSave(value -> {
                    value.restart = 9;
                    value.immediate = 2;
                }).accepted());
                assertEquals(5, handle.data().restart);
                assertEquals(1, handle.data().immediate);
                assertEquals(8, handle.pending().orElseThrow().restart);
            }
        }
    }

    @Test
    void loadingAnEditedFileStagesRatherThanActivatesRestartValues(@TempDir Path directory)
        throws Exception {
        try (var platform = mockStatic(Platform.class)) {
            platform.when(Platform::getConfigDir).thenReturn(directory.toAbsolutePath().normalize());
            platform.when(Platform::isClient).thenReturn(true);
            try (ConfigHandle<Preferences> handle = handle(directory)) {
                Files.writeString(handle.path().orElseThrow(), "{ restart: 12, immediate: 4 }");
                handle.load();
                assertEquals(5, handle.data().restart);
                assertEquals(4, handle.data().immediate);
                assertEquals(12, handle.pending().orElseThrow().restart);
            }
        }
    }

    private static ConfigHandle<Preferences> handle(Path directory) {
        return TestFixtures.handle(Preferences.class, directory).label("mod").create();
    }

    @Test
    void desiredValuesCannotPublishAnInvalidActiveCombination(@TempDir Path directory) {
        try (var platform = mockStatic(Platform.class)) {
            platform.when(Platform::getConfigDir).thenReturn(directory.toAbsolutePath().normalize());
            platform.when(Platform::isClient).thenReturn(true);
            try (ConfigHandle<LinkedPreferences> handle = TestFixtures.handle(LinkedPreferences.class, directory)
                .label("mod").create()) {
                assertFalse(handle.update(value -> {
                    value.capacity = 10;
                    value.usage = 8;
                }).accepted());
                assertEquals(5, handle.data().capacity);
                assertEquals(1, handle.data().usage);
                assertTrue(handle.pending().isEmpty());
                assertTrue(handle.update(value -> value.capacity = 10).accepted());
                assertFalse(handle.update(value -> value.usage = 8).accepted());
                assertEquals(10, handle.pending().orElseThrow().capacity);
                assertEquals(1, handle.pending().orElseThrow().usage);
            }
        }
    }

    @Config(name = "linked-preferences", type = ConfigType.CLIENT)
    static class LinkedPreferences implements ConfigExtension {
        @Property(restart = true)
        int capacity = 5;
        int usage = 1;

        @Override
        public void validate(List<Violation> violations) {
            if (usage > capacity) {
                violations.add(Violation.of("capacity", "usage must not exceed capacity"));
            }
        }
    }

    @Config(name = "preferences", type = ConfigType.CLIENT)
    static class Preferences {
        @Property(restart = true)
        @Range(min = 1)
        int restart = 5;
        int immediate = 1;
    }
}
