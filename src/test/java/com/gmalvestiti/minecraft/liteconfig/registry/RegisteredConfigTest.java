package com.gmalvestiti.minecraft.liteconfig.registry;

import com.gmalvestiti.minecraft.liteconfig.api.LiteConfig;
import com.gmalvestiti.minecraft.liteconfig.api.ConfigType;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Config;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;
import com.gmalvestiti.minecraft.liteconfig.exception.LiteConfigException;
import com.gmalvestiti.minecraft.liteconfig.storage.ConfigFileOwnership;
import com.gmalvestiti.minecraft.liteconfig.platform.Platform;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import com.gmalvestiti.minecraft.liteconfig.support.ConfigRegistryIsolation;
import com.gmalvestiti.minecraft.liteconfig.support.RegisteredConfigs;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

@ExtendWith(ConfigRegistryIsolation.class)
class RegisteredConfigTest {

    @Config(name = "transactional")
    static class InvalidTransactionalConfig {
        public TestFixtures.ChildConfig child = new TestFixtures.ChildConfig();
    }

    @Config(name = "transactional")
    static class ValidTransactionalConfig {
        public int value = 1;
    }

    @Config(name = "client", type = ConfigType.CLIENT)
    static class ClientConfig {
        public int value = 7;
    }

    @Test
    void testClientOwnershipUsesPhysicalEnvironmentWithoutGameInstances(@TempDir Path tempDir) {
        Path installation = tempDir.resolve("installation");
        RegisteredConfig<ClientConfig> registration = create(ClientConfig.class, installation);
        assertEquals(7, registration.state().published().value);
        assertEquals(Platform.isClient(), registration.isActive());
        assertEquals(Platform.isClient(), registration.isLocallyWritable());
        if (!Platform.isClient()) {
            assertFalse(Files.exists(installation));
        }
    }

    @Test
    void testWiresEveryCollaborator(@TempDir Path tempDir) {
        RegisteredConfig<TestFixtures.ConfigWithExtension> registration =
            create(TestFixtures.ConfigWithExtension.class, tempDir);

        assertSame(TestFixtures.ConfigWithExtension.class, registration.model().type());
        assertEquals("mod", registration.model().scope().modId());
        assertNotNull(registration.engine());
        assertNotNull(registration.guard());
        assertNotNull(registration.holderEvents());
        assertNotNull(registration.exceptionHandler());
        assertNotNull(registration.state().published());
        assertEquals(ConfigType.SERVER, registration.pathResolver().type());
        assertEquals(tempDir.toAbsolutePath().normalize(), registration.pathResolver().baseDirectory());
        assertTrue(registration.pathResolver().activePath().isPresent());
    }

    @Test
    void testValidatesTheModelBeforeWiring(@TempDir Path tempDir) {
        assertThrows(LiteConfigException.class,
            () -> create(TestFixtures.ParentWithConfigRef.class, tempDir));
    }

    @Test
    void testRunsValidatorsThroughTheAssembledGuard(@TempDir Path tempDir) {
        RegisteredConfig<TestFixtures.SimpleConfig> registration =
            create(TestFixtures.SimpleConfig.class, tempDir);

        assertDoesNotThrow(() -> registration.guard().validate(new TestFixtures.SimpleConfig()));
    }

    @Test
    void testFailedRegistrationReleasesItsPathClaim(@TempDir Path tempDir) {
        ConfigFileOwnership ownership = new ConfigFileOwnership();

        assertThrows(
            LiteConfigException.class,
            () -> RegisteredConfigs.create(
                InvalidTransactionalConfig.class, new ConfigScope("mod"), tempDir, ownership));

        RegisteredConfig<ValidTransactionalConfig> registration =
            RegisteredConfigs.create(ValidTransactionalConfig.class, new ConfigScope("mod"), tempDir, ownership);
        assertEquals(1, registration.state().published().value);
    }

    @Test
    void testBuildingThroughThePublicApiProducesAWorkingHolder(@TempDir Path tempDir) {
        assertNotNull(
            TestFixtures.holder(TestFixtures.SimpleConfig.class, tempDir)
                .identifier("mod")
                .create());
    }

    private static <T> RegisteredConfig<T> create(Class<T> type, Path tempDir) {
        return RegisteredConfigs.create(type, new ConfigScope("mod"), tempDir, new ConfigFileOwnership());
    }
}
