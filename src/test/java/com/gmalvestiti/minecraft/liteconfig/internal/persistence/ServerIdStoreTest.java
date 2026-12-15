package com.gmalvestiti.minecraft.liteconfig.internal.persistence;

import com.gmalvestiti.minecraft.liteconfig.LiteConfigCommon;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ServerIdStoreTest {

    @Test
    void replacesMalformedServerIdWithAStablePersistedIdentity(@TempDir Path worldRoot) throws Exception {
        Path idFile = worldRoot.resolve(LiteConfigCommon.MOD_ID).resolve("server-id");
        Files.createDirectories(idFile.getParent());
        Files.writeString(idFile, "not-a-uuid");

        UUID repaired = ServerIdStore.load(worldRoot);

        assertEquals(repaired, UUID.fromString(Files.readString(idFile)));
        assertEquals(repaired, ServerIdStore.load(worldRoot));
    }
}
