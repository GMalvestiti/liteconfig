package com.gmalvestiti.minecraft.liteconfig.internal.persistence.format;

import com.gmalvestiti.minecraft.liteconfig.api.annotations.Property;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.DeclaredConfig;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.DeclaredProperty;

import java.util.List;

/**
 * Answers what the codecs need to know about a config class.
 *
 * <p>Lookups are keyed by the name in the file rather than the Java field name, so
 * {@link Property#name()} renames resolve here.
 */
final class TextFormatHelper {

    private TextFormatHelper() {}

    static DeclaredProperty property(Class<?> owner, String key) {
        return owner == null ? null : DeclaredConfig.of(owner).property(key);
    }

    static int version(Class<?> type) {
        return type == null ? 0 : DeclaredConfig.of(type).version();
    }

    static String comment(Class<?> type) {
        return type == null ? null : block(DeclaredConfig.of(type).comment());
    }

    static String comment(DeclaredProperty property) {
        if (property == null) {
            return null;
        }

        return property.comment().isEmpty() ? comment(property.type()) : block(property.comment());
    }

    private static String block(List<String> lines) {
        return lines.isEmpty() ? null : String.join("\n", lines);
    }
}
