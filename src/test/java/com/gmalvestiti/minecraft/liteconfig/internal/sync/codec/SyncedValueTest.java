package com.gmalvestiti.minecraft.liteconfig.internal.sync.codec;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SyncedValueTest {

    @Test
    void testFieldChainHasStableValueEquality() throws NoSuchFieldException {
        Field field = Fields.class.getDeclaredField("first");
        Field otherField = Fields.class.getDeclaredField("second");
        List<Field> chain = new ArrayList<>(List.of(field));
        SyncedValue value = new SyncedValue("first", chain, String.class, null, "string", false);
        SyncedValue equal = new SyncedValue("first", List.of(field), String.class, null, "string", false);

        chain.add(otherField);

        assertEquals(equal, value);
        assertEquals(equal.hashCode(), value.hashCode());
        assertNotEquals(new SyncedValue("first", chain, String.class, null, "string", false), value);
        List<Field> storedChain = value.chain();
        assertThrows(UnsupportedOperationException.class, () -> storedChain.add(otherField));
        assertTrue(value.toString().contains(field.toString()));
    }

    private static class Fields {
        String first;
        String second;
    }
}
