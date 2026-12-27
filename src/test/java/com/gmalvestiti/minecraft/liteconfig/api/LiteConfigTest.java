package com.gmalvestiti.minecraft.liteconfig.api;

import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.LiteConfigException;
import com.gmalvestiti.minecraft.liteconfig.api.spi.Violation;
import com.gmalvestiti.minecraft.liteconfig.api.spi.StateCloner;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Config;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Property;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Range;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import com.gmalvestiti.minecraft.liteconfig.support.ConfigRegistryIsolation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(ConfigRegistryIsolation.class)
class LiteConfigTest {

    @Test
    void testSupportsLifecycleOperations(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.ConfigWithExtension> handle = TestFixtures.handle(TestFixtures.ConfigWithExtension.class, tempDir)
            .label("mod")
            .create();

        assertEquals(1, handle.data().value);

        handle.update(cfg -> cfg.value = 4);
        assertEquals(4, handle.data().value);

        handle.updateAndSave(cfg -> cfg.value = 6);
        assertEquals(6, handle.data().value);

        handle.update(cfg -> cfg.value = 2);
        handle.save();

        handle.update(cfg -> cfg.value = 8);
        handle.load();
        assertEquals(2, handle.data().value);
        assertTrue(handle.data().afterLoadCalled);
    }

    @Test
    void testLifecycleOperationsCompleteBeforeTheNextCall(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.ConfigWithExtension> handle = TestFixtures.handle(TestFixtures.ConfigWithExtension.class, tempDir)
            .label("mod")
            .create();

        handle.update(cfg -> cfg.value = 3);
        assertEquals(3, handle.data().value);
        handle.save();
        handle.update(cfg -> cfg.value = 9);
        assertEquals(9, handle.data().value);
        handle.load();

        assertEquals(3, handle.data().value);
    }

    @Test
    void testRejectsInvalidDefaultsDuringConstruction(@TempDir Path tempDir) {
        ConfigBuilder<TestFixtures.InvalidDefaultsConfig> builder =
            TestFixtures.handle(TestFixtures.InvalidDefaultsConfig.class, tempDir)
                .label("mod");

        LiteConfigException failure = assertThrows(LiteConfigException.class, builder::create);
        assertEquals(ConfigError.VALIDATION_FAILED, failure.error());
    }

    @Test
    void testRejectsInvalidMutations(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.StrictUpdateConfigWithExtension> handle =
            TestFixtures.handle(TestFixtures.StrictUpdateConfigWithExtension.class, tempDir)
            .label("mod")
            .create();

        LiteConfigException failure = assertThrows(
            LiteConfigException.class,
            () -> handle.update(cfg -> cfg.value = -1)
        );
        assertEquals(ConfigError.VALIDATION_FAILED, failure.error());
    }

    @Test
    void testReportsAMissingMutatorAsADefect(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.ConfigWithExtension> handle = handle(tempDir);

        for (Executable operation : List.<Executable>of(
            () -> handle.update(null),
            () -> handle.updateAndSave(null))) {
            assertEquals(ConfigError.UNEXPECTED_FAILURE, assertThrows(LiteConfigException.class, operation).error());
        }
    }

    @Test
    void testRejectsNestedOperationsOnTheSameHandle(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.ConfigWithExtension> handle = handle(tempDir);

        LiteConfigException failure = assertThrows(
            LiteConfigException.class,
            () -> handle.update(cfg -> handle.save()));

        assertEquals(ConfigError.NESTED_CONFIG_OPERATION, failure.error());
        assertEquals(1, handle.data().value);
    }

    @Test
    void testRejectsNestedOperationsAcrossHandlesSharingTheSameState(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.ConfigWithExtension> handle = handle(tempDir);
        ConfigHandle<TestFixtures.ConfigWithExtension> second = handle(tempDir);

        LiteConfigException failure = assertThrows(
            LiteConfigException.class,
            () -> handle.update(cfg -> second.update(state -> state.value = 9))
        );

        assertEquals(ConfigError.NESTED_CONFIG_OPERATION, failure.error());
        assertEquals(1, handle.data().value);
        assertEquals(1, second.data().value);
    }

    @Test
    void testRestoresDefaultsWhenStoredValuesFailValidation(@TempDir Path tempDir) throws Exception {
        ConfigHandle<TestFixtures.ConfigWithExtension> handle = TestFixtures.handle(TestFixtures.ConfigWithExtension.class, tempDir)
            .label("mod")
            .create();
        handle.save();
        Files.writeString(tempDir.resolve("with-extension.json5"), "{\"value\":-5}");

        handle.load();

        assertEquals(1, handle.data().value);
    }

    @Test
    void testPropagatesStoredValidationFailuresUnderStrictReads(@TempDir Path tempDir) throws Exception {
        ConfigHandle<TestFixtures.StrictReadConfigWithExtension> handle =
            TestFixtures.handle(TestFixtures.StrictReadConfigWithExtension.class, tempDir)
            .label("mod")
            .create();
        handle.save();
        Files.writeString(tempDir.resolve("strict-read-with-extension.json5"), "{\"value\":-5}");

        LiteConfigException failure = assertThrows(LiteConfigException.class, handle::load);
        assertEquals(ConfigError.VALIDATION_FAILED, failure.error());
    }

    @Test
    void testCancelsInvalidUpdatesUnderFallbackPolicy(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.ConfigWithExtension> handle = TestFixtures.handle(TestFixtures.ConfigWithExtension.class, tempDir)
            .label("mod")
            .create();

        OperationResult rejected = handle.updateAndSave(cfg -> cfg.value = -1);

        assertEquals(1, handle.data().value);
        assertFalse(rejected.accepted());
        assertEquals(List.of("nonNegative"), rejected.violations().stream().map(Violation::id).toList());
    }

    @Test
    void testReturnsTheViolationsBehindEveryFallbackRejection(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.ConfigWithExtension> handle = TestFixtures.handle(TestFixtures.ConfigWithExtension.class, tempDir)
            .label("mod")
            .create();

        assertTrue(handle.update(cfg -> cfg.value = 5).accepted());
        assertTrue(handle.updateAndSave(cfg -> cfg.value = 6).accepted());

        for (Supplier<OperationResult> rejecting : List.<Supplier<OperationResult>>of(
            () -> handle.update(cfg -> cfg.value = -1),
            () -> handle.updateAndSave(cfg -> cfg.value = -1))) {
            OperationResult result = rejecting.get();
            assertInstanceOf(OperationResult.Rejected.class, result);
            List<Violation> rejected = result.violations();
            assertEquals(1, rejected.size());
            assertEquals("nonNegative", rejected.getFirst().id());
            assertEquals("value must be >= 0", rejected.getFirst().message());
        }
        assertEquals(6, handle.data().value);
    }

    @Test
    void testCarriesTheViolationsOnStrictRejections(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.StrictUpdateConfigWithExtension> handle =
            TestFixtures.handle(TestFixtures.StrictUpdateConfigWithExtension.class, tempDir)
            .label("mod")
            .create();

        LiteConfigException failure = assertThrows(
            LiteConfigException.class,
            () -> handle.update(cfg -> cfg.value = -1)
        );

        assertEquals(ConfigError.VALIDATION_FAILED, failure.error());
        assertEquals(List.of("nonNegative"), failure.violations().stream().map(Violation::id).toList());
        List<Violation> violations = failure.violations();
        assertThrows(UnsupportedOperationException.class, violations::clear);
    }

    @Test
    void testNeverDegradesABuggyValidatorEvenUnderFallbackPolicy(@TempDir Path tempDir) {
        ConfigHandle<TestFixtures.ThrowingValidatorConfig> handle =
            TestFixtures.handle(TestFixtures.ThrowingValidatorConfig.class, tempDir)
                .label("mod")
                .create();

        LiteConfigException failure = assertThrows(LiteConfigException.class,
            () -> handle.update(cfg -> cfg.value = -1));

        assertEquals(ConfigError.VALIDATOR_FAILED, failure.error());
    }

    @Test
    void testUsesTheConfigsCustomStateCloner(@TempDir Path tempDir) {
        CustomCloner.copies = 0;
        ConfigHandle<CustomClonerConfig> handle = TestFixtures.handle(CustomClonerConfig.class, tempDir)
            .label("mod")
            .create();

        assertEquals(1, handle.data().value);
        assertTrue(CustomCloner.copies > 0);
    }

    @Test
    void testRejectsRootsWithoutConfigAnnotation(@TempDir Path tempDir) {
        ConfigBuilder<UnannotatedConfig> builder =
            TestFixtures.handle(UnannotatedConfig.class, tempDir)
                .label("mod");

        LiteConfigException failure = assertThrows(LiteConfigException.class, builder::create);
        assertEquals(ConfigError.MISSING_CONFIG_MARKER, failure.error());
    }

    @Test
    void testInvokesFieldListenersOnlyForAcceptedChanges(@TempDir Path tempDir) {
        PropertyListenerConfig.EVENTS.clear();
        ConfigHandle<PropertyListenerConfig> handle = TestFixtures.handle(PropertyListenerConfig.class, tempDir)
            .label("mod")
            .create();

        handle.update(config -> config.value = 4);
        handle.update(config -> config.value = 4);
        OperationResult rejected = handle.update(config -> config.value = -1);

        assertFalse(rejected.accepted());
        assertEquals(List.of(new ListenerInvocation(1, 4, false)), List.copyOf(PropertyListenerConfig.EVENTS));
    }

    @Test
    void testInvokesFieldListenersForLoad(@TempDir Path tempDir) {
        PropertyListenerConfig.EVENTS.clear();
        ConfigHandle<PropertyListenerConfig> handle = TestFixtures.handle(PropertyListenerConfig.class, tempDir)
            .label("mod")
            .create();

        handle.updateAndSave(config -> config.value = 4);
        handle.update(config -> config.value = 7);
        handle.load();

        assertEquals(
            List.of(
                new ListenerInvocation(1, 4, false),
                new ListenerInvocation(4, 7, false),
                new ListenerInvocation(7, 4, false)
            ),
            List.copyOf(PropertyListenerConfig.EVENTS)
        );
    }

    @Test
    void testRejectsAnInvalidFieldListenerDuringHandleConstruction(@TempDir Path tempDir) {
        ConfigBuilder<InvalidPropertyListenerConfig> builder =
            TestFixtures.handle(InvalidPropertyListenerConfig.class, tempDir)
                .label("mod");

        LiteConfigException failure = assertThrows(LiteConfigException.class, builder::create);

        assertEquals(ConfigError.INVALID_PROPERTY_LISTENER, failure.error());
    }

    private static ConfigHandle<TestFixtures.ConfigWithExtension> handle(Path tempDir) {
        return TestFixtures.handle(TestFixtures.ConfigWithExtension.class, tempDir)
            .label("mod")
            .create();
    }

    @Config(name = "custom-cloner", stateCloner = CustomCloner.class)
    public static class CustomClonerConfig {
        public int value = 1;
    }

    public static class CustomCloner implements StateCloner<CustomClonerConfig> {
        private static int copies;

        @Override
        public CustomClonerConfig copy(CustomClonerConfig source) {
            copies++;
            CustomClonerConfig copy = new CustomClonerConfig();
            copy.value = source.value;
            return copy;
        }
    }

    @Config(name = "property-listeners")
    public static class PropertyListenerConfig {

        private static final List<ListenerInvocation> EVENTS = new ArrayList<>();

        @Property(listener = "recordChange")
        @Range(min = 0)
        public int value = 1;

        @SuppressWarnings("java:S1144")
        private void recordChange(Integer oldValue, Integer newValue, boolean fromSync) {
            EVENTS.add(new ListenerInvocation(oldValue, newValue, fromSync));
        }
    }

    @Config(name = "invalid-property-listener")
    public static class InvalidPropertyListenerConfig {

        @Property(listener = "recordChange")
        public int value = 1;

        @SuppressWarnings({"java:S1144", "java:S1172"})
        private void recordChange(int oldValue, int newValue, boolean fromSync) {}
    }

    public static class UnannotatedConfig {}

    private record ListenerInvocation(int oldValue, int newValue, boolean fromSync) {}
}
