package com.gmalvestiti.minecraft.liteconfig.registry;

import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;
import com.gmalvestiti.minecraft.liteconfig.network.ConfigSyncRegistry;
import com.gmalvestiti.minecraft.liteconfig.internal.persistence.ConfigFileOwnership;

import java.nio.file.Path;
import java.util.function.Consumer;

final class RegistrationFactory {

    private RegistrationFactory() {}

    @SuppressWarnings("java:S1181")
    static <T> RegisteredConfig<T> create(
        Class<T> type,
        ConfigScope scope,
        Path baseDirectory,
        ConfigFileOwnership ownership,
        Consumer<? super RegisteredConfig<T>> afterCreation,
        Consumer<? super RegisteredConfig<T>> onRegistryRelease
    ) {
        RegisteredConfig<T> registration = RegisteredConfig.create(
            type, scope, baseDirectory, ownership, afterCreation, onRegistryRelease);

        try {
            ConfigSyncRegistry.register(registration);
            return registration;
        } catch (RuntimeException | Error failure) {
            try {
                registration.access().close();
            } catch (RuntimeException | Error cleanupFailure) {
                if (failure != cleanupFailure) {
                    failure.addSuppressed(cleanupFailure);
                }
            }
            throw failure;
        }
    }
}
