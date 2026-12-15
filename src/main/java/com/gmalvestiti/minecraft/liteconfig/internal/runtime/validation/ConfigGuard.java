package com.gmalvestiti.minecraft.liteconfig.internal.runtime.validation;

import com.gmalvestiti.minecraft.liteconfig.api.spi.Violation;
import com.gmalvestiti.minecraft.liteconfig.internal.schema.ConfigModel;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;
import com.gmalvestiti.minecraft.liteconfig.internal.runtime.validation.check.ConstraintValidator;
import com.gmalvestiti.minecraft.liteconfig.internal.runtime.validation.check.ExtensionValidator;
import com.gmalvestiti.minecraft.liteconfig.internal.runtime.validation.check.AllowedValueNormalizer;
import com.gmalvestiti.minecraft.liteconfig.internal.runtime.validation.check.RestartInspector;

import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public final class ConfigGuard<T> {

    private final ConfigScope scope;
    private final String typeName;
    private final Consumer<? super T> syncValidator;
    private final AllowedValueNormalizer normalizer;
    private final ConstraintValidator constraints;
    private final ExtensionValidator extension;
    private final RestartInspector restart;

    public ConfigGuard(ConfigModel<T> model, Consumer<? super T> syncValidator) {
        this.syncValidator = syncValidator;
        this.scope = model.scope();
        this.typeName = model.typeName();
        this.normalizer = new AllowedValueNormalizer(model.fieldAccess(), model.fields());
        this.constraints = new ConstraintValidator(model.fieldAccess(), model.fields(), model.metadata());
        this.extension = new ExtensionValidator(model.scope(), model.type().getSimpleName());
        this.restart = new RestartInspector(model.fieldAccess(), model.fields());
    }

    public void normalize(T candidate) {
        normalizer.normalize(candidate);
    }

    public void normalizeAndValidate(T candidate) {
        normalize(candidate);
        validate(candidate);
    }

    public void validate(T candidate) {
        List<Violation> violations = collectViolations(candidate);

        if (!violations.isEmpty()) {
            throw scope.exception(ConfigError.VALIDATION_FAILED, violations, typeName, summary(violations));
        }

        if (syncValidator != null) {
            syncValidator.accept(candidate);
        }
    }

    List<Violation> collectViolations(T candidate) {
        List<Violation> declared = constraints.validate(candidate);

        return declared.isEmpty() ? extension.validate(candidate) : declared;
    }

    public void rejectRestartChanges(T current, T candidate) {
        List<Violation> violations = restart.violations(current, candidate);

        if (!violations.isEmpty()) {
            throw scope.exception(ConfigError.RESTART_FIELD_CHANGED, violations, typeName, summary(violations));
        }
    }

    public void keepRestartValues(T current, T candidate) {
        restart.keepCurrent(current, candidate);
    }

    public boolean hasRestartChanges(T current, T candidate) {
        return restart.hasChanges(current, candidate);
    }

    private static String summary(List<Violation> violations) {
        return violations.stream().map(Violation::message).collect(Collectors.joining("; "));
    }
}
