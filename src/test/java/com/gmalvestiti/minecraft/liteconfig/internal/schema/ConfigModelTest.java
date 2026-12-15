package com.gmalvestiti.minecraft.liteconfig.internal.schema;

import com.gmalvestiti.minecraft.liteconfig.api.annotations.Config;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

class ConfigModelTest {

    @Test
    void testReusesImmutableStructureAndKeepsMetadataRegistrationScoped() {
        ConfigModel<TestFixtures.SimpleConfig> first =
            ConfigModel.of(TestFixtures.SimpleConfig.class, new ConfigScope("first"));
        ConfigModel<TestFixtures.SimpleConfig> second =
            ConfigModel.of(TestFixtures.SimpleConfig.class, new ConfigScope("second"));

        assertSame(first.fields(), second.fields());
        assertSame(DeclaredConfig.of(first.type()), DeclaredConfig.of(second.type()));
        assertNotSame(first.metadata(), second.metadata());
    }

    @Test
    void evaluatesDefaultsForEachRegistration() {
        CountedDefaults.constructions = 0;

        ConfigModel.of(CountedDefaults.class, new ConfigScope("first"));
        ConfigModel.of(CountedDefaults.class, new ConfigScope("second"));

        assertEquals(2, CountedDefaults.constructions);
    }

    @Config(name = "counted-defaults")
    static class CountedDefaults {
        static int constructions;
        int value = 1;

        CountedDefaults() {
            constructions++;
        }
    }
}
