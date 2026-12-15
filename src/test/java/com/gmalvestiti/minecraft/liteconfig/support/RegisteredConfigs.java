package com.gmalvestiti.minecraft.liteconfig.support;

import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;
import com.gmalvestiti.minecraft.liteconfig.registry.RegisteredConfig;
import com.gmalvestiti.minecraft.liteconfig.internal.persistence.ConfigFileOwnership;

import java.nio.file.Path;

public final class RegisteredConfigs {

    private RegisteredConfigs() {}

    public static <T> RegisteredConfig<T> create(
        Class<T> type,
        ConfigScope scope,
        Path baseDirectory,
        ConfigFileOwnership ownership
    ) {
        return RegisteredConfig.create(type, scope, baseDirectory, ownership, ignored -> {});
    }
}
