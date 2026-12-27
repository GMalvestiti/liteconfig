package com.gmalvestiti.minecraft.liteconfig.internal.schema;

import com.gmalvestiti.minecraft.liteconfig.api.SyncMode;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Property;
import com.gmalvestiti.minecraft.liteconfig.api.annotations.Range;
import com.gmalvestiti.minecraft.liteconfig.support.TestFixtures;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeclaredPropertyTest {

    @Test
    void unannotatedFieldsKeepInheritedSyncAndEmptyDeclarations() {
        DeclaredProperty property = DeclaredConfig.of(TestFixtures.SimpleConfig.class).property("value");

        assertEquals(SyncMode.INHERIT, property.sync());
        assertTrue(property.comment().isEmpty());
        assertTrue(property.translationKey().isEmpty());
        assertTrue(property.listener().isEmpty());
        assertTrue(property.listenerProblem().isEmpty());
        assertTrue(property.constraints().isEmpty());
        assertTrue(property.problems().isEmpty());
        assertFalse(property.restart());
    }

    @Test
    void preservesKeysCommentsConstraintsAndInheritedListenerResolution() throws Exception {
        DeclaredConfig declaration = DeclaredConfig.of(Fields.class);
        DeclaredProperty property = declaration.property("hud-scale");

        assertSame(property, DeclaredConfig.of(Fields.class).property("hud-scale"));
        assertEquals("hudScale", property.fieldName());
        assertEquals(Fields.class.getDeclaredField("hudScale"), property.field());
        assertEquals(int.class, property.type());
        assertEquals(int.class, property.declaredType());
        assertEquals(List.of("HUD scale.", "", "Requires restart.", ""), property.comment());
        assertEquals("mod.config.hudScale", property.translationKey().orElseThrow());
        assertEquals(SyncMode.DISABLED, property.sync());
        assertTrue(property.restart());
        assertEquals(1.0, property.constraints().min().orElseThrow());
        assertEquals(8.0, property.constraints().max().orElseThrow());
        assertEquals(ListenerOwner.class, property.listener().orElseThrow().getDeclaringClass());
        assertTrue(property.listenerProblem().isEmpty());
        assertTrue(property.problems().isEmpty());
        List<String> comment = property.comment();
        assertThrows(UnsupportedOperationException.class, () -> comment.add("changed"));
    }

    @Test
    void retainsBothListenerAndConstraintProblems() {
        DeclaredProperty property = DeclaredConfig.of(BrokenFields.class).property("value");

        assertTrue(property.listener().isEmpty());
        assertTrue(property.listenerProblem().isPresent());
        assertFalse(property.problems().isEmpty());
    }

    static class Fields extends ListenerOwner {
        @Property(name = "hud-scale", comment = {"HUD scale.\n", "Requires restart.\r\n"},
            translationKey = "mod.config.hudScale", restart = true, sync = SyncMode.DISABLED,
            listener = "changed")
        @Range(min = 1, max = 8)
        int hudScale = 2;
    }

    static class ListenerOwner {
        @SuppressWarnings({"java:S1144", "java:S1172"})
        private void changed(Integer previous, Integer next, boolean remote) {}
    }

    static class BrokenFields {
        @Property(listener = "missing")
        @Range(min = 10, max = 1)
        int value = 5;
    }
}
