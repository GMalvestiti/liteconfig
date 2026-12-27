package com.gmalvestiti.minecraft.liteconfig.internal.runtime.validation.check;

import com.gmalvestiti.minecraft.liteconfig.api.metadata.ConfigConstraints;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.ConfigFieldPlan;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.DeclaredProperty;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.reflection.ConfigFieldAccess;

import java.util.Set;

public final class AllowedValueNormalizer {

    private final ConfigFieldAccess fieldAccess;
    private final ConfigFieldPlan fields;

    public AllowedValueNormalizer(ConfigFieldAccess fieldAccess, ConfigFieldPlan fields) {
        this.fieldAccess = fieldAccess;
        this.fields = fields;
    }

    public void normalize(Object candidate) {
        if (candidate != null) {
            normalize(candidate, null);
        }
    }

    private void normalize(Object owner, Set<Object> ancestors) {
        Set<Object> path = ancestors;

        try {
            for (DeclaredProperty property : fields.properties(owner.getClass())) {
                if (!property.constraints().allowedValues().isEmpty()) {
                    normalizeChoice(property, owner);
                } else if (fields.descendable(property)) {
                    Object value = fieldAccess.read(property.field(), owner);

                    if (value != null) {
                        path = IdentityTraversalPath.extend(path, owner);

                        if (!path.contains(value)) {
                            normalize(value, path);
                        }
                    }
                }
            }
        } finally {
            if (path != null) {
                path.remove(owner);
            }
        }
    }

    private void normalizeChoice(DeclaredProperty property, Object owner) {
        ConfigConstraints constraints = property.constraints();

        if (fieldAccess.read(property.field(), owner) instanceof String text) {
            String normalized = constraints.normalization().apply(text, constraints.trim());
            if (!normalized.equals(text)) {
                fieldAccess.write(property.field(), owner, normalized);
            }
        }
    }
}
