package com.gmalvestiti.minecraft.liteconfig.internal.runtime.validation.check;

import com.gmalvestiti.minecraft.liteconfig.api.spi.Violation;
import com.gmalvestiti.minecraft.liteconfig.api.metadata.ConfigConstraints;
import com.gmalvestiti.minecraft.liteconfig.api.metadata.ConfigProperty;
import com.gmalvestiti.minecraft.liteconfig.api.metadata.ConfigMetadata;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.ConfigFieldPlan;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.DeclaredProperty;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.reflection.ConfigFieldAccess;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public final class ConstraintValidator {

    private final ConfigFieldAccess fieldAccess;
    private final ConfigFieldPlan fields;
    private final Set<String> requiredChoices;
    private final Set<String> requiredObjects;

    public ConstraintValidator(ConfigFieldAccess fieldAccess, ConfigFieldPlan fields, ConfigMetadata metadata) {
        this.fieldAccess = fieldAccess;
        this.fields = fields;
        this.requiredChoices = metadata.flatten()
            .filter(property -> !property.constraints().allowedValues().isEmpty())
            .filter(property -> property.defaultValue() != null)
            .map(ConfigProperty::path)
            .collect(Collectors.toUnmodifiableSet());
        this.requiredObjects = requiredObjects(metadata);
    }

    public List<Violation> validate(Object candidate) {
        if (candidate == null) {
            return List.of();
        }

        List<Violation> violations = new ArrayList<>();
        collect(candidate, "", null, violations);

        return violations.isEmpty() ? List.of() : Collections.unmodifiableList(violations);
    }

    private void collect(Object owner, String prefix, Set<Object> ancestors, List<Violation> violations) {
        Set<Object> trail = ancestors;

        try {
            for (DeclaredProperty property : fields.properties(owner.getClass())) {
                Object child = checkProperty(property, owner, prefix, violations);

                if (child != null) {
                    trail = IdentityTraversalPath.extend(trail, owner);

                    if (!trail.contains(child)) {
                        collect(child, PropertyRules.path(prefix, property.key()), trail, violations);
                    }
                }
            }
        } finally {
            if (trail != null) {
                trail.remove(owner);
            }
        }
    }

    /** Checks one property and returns the nested object still to be checked, if any. */
    private Object checkProperty(
        DeclaredProperty property,
        Object owner,
        String prefix,
        List<Violation> violations
    ) {
        ConfigConstraints constraints = property.constraints();
        boolean descendable = fields.descendable(property);

        if (constraints.isEmpty() && !descendable) {
            return null;
        }

        Object value = fieldAccess.read(property.field(), owner);

        if (!constraints.isEmpty()) {
            PropertyRules.check(constraints, prefix, property.key(), value, requiredChoices, violations);
        }

        if (!descendable) {
            return null;
        }

        String path = PropertyRules.path(prefix, property.key());
        if (value == null && requiredObjects.contains(path)) {
            violations.add(Violation.atPath("required." + path, path, "%s must not be null".formatted(path)));
        }

        return value;
    }

    private static Set<String> requiredObjects(ConfigMetadata metadata) {
        Set<String> required = new LinkedHashSet<>();

        for (ConfigProperty property : metadata.synced()) {
            String path = property.path();
            int separator = path.indexOf('.');

            while (separator >= 0) {
                required.add(path.substring(0, separator));
                separator = path.indexOf('.', separator + 1);
            }
        }

        return Set.copyOf(required);
    }
}
