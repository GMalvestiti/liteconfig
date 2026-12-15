package com.gmalvestiti.minecraft.liteconfig.api.metadata;

import com.gmalvestiti.minecraft.liteconfig.api.PropertyNormalization;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

class ConfigPropertyTest {

    @Test
    @SuppressWarnings("unchecked")
    void nestedCollectionsInArrayDefaultsAreCopiedForEachRead() {
        List<String>[] defaults = new List[]{new ArrayList<>(List.of("default"))};
        ConfigConstraints constraints = new ConfigConstraints(
            OptionalDouble.empty(), OptionalDouble.empty(), Optional.empty(),
            OptionalInt.empty(), OptionalInt.empty(), List.of(),
            false, false, false, false, false, PropertyNormalization.NONE, false);
        ConfigProperty property = new ConfigProperty(
            "values", "values", "values", List[].class, List[].class, defaults, List.of(), Optional.empty(),
            false, false, constraints, List.of());

        assertEquals(List[].class, property.declaredType());
        List<String>[] firstRead = (List<String>[]) property.defaultValue();
        List<String>[] secondRead = (List<String>[]) property.defaultValue();

        assertNotSame(firstRead, secondRead);
        assertNotSame(firstRead[0], secondRead[0]);
        assertEquals(List.of("default"), secondRead[0]);
    }
}
