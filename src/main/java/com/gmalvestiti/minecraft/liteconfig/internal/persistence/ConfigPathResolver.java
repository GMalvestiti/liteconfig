package com.gmalvestiti.minecraft.liteconfig.internal.persistence;

import com.gmalvestiti.minecraft.liteconfig.api.annotations.Config;
import com.gmalvestiti.minecraft.liteconfig.api.ConfigType;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigError;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;
import com.gmalvestiti.minecraft.liteconfig.exception.LiteConfigException;
import com.gmalvestiti.minecraft.liteconfig.platform.Platform;
import com.gmalvestiti.minecraft.liteconfig.shared.LiteConfigPaths;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/** Resolves instance and world paths and owns a registration's active file claim until close. */
public final class ConfigPathResolver {

    private static final AtomicReference<Path> CONFIG_DIR_OVERRIDE = new AtomicReference<>();

    private final Class<?> configType;
    private final ConfigScope scope;
    private final Path baseDirectory;
    private final ConfigFileOwnership ownership;
    private final ConfigType type;
    private final Path relativePath;
    private final Path installationPath;
    private final Path pendingRestartPath;
    private final AtomicReference<Path> claimed = new AtomicReference<>();
    private final AtomicReference<Path> worldDirectory = new AtomicReference<>();
    private final AtomicReference<Path> worldPath = new AtomicReference<>();
    private volatile boolean closed;

    public ConfigPathResolver(
        Class<?> configType,
        Path baseDirectory,
        ConfigScope scope,
        ConfigFileOwnership ownership
    ) {
        this.configType = Objects.requireNonNull(configType, "configType");
        this.baseDirectory = baseDirectory.toAbsolutePath().normalize();
        this.scope = scope;
        this.ownership = ownership;

        Config declaration = configType.getAnnotation(Config.class);
        if (declaration == null) {
            throw scope.exception(ConfigError.MISSING_CONFIG_MARKER, configType.getName());
        }

        this.type = declaration.type();
        this.installationPath = pathForConfig(configType, declaration, this.baseDirectory);
        this.relativePath = this.baseDirectory.relativize(installationPath);
        this.pendingRestartPath = LiteConfigPaths.servers(LiteConfigPaths.root(this.baseDirectory))
            .resolve(LiteConfigPaths.PENDING_WORLD_DIRECTORY).resolve(relativePath);
    }

    public static Path baseDirectory(Class<?> configType, ConfigScope scope) {
        Path override = CONFIG_DIR_OVERRIDE.get();
        Path platform = override == null ? Platform.getConfigDir() : override;
        Config declaration = configType.getAnnotation(Config.class);
        if (declaration == null || declaration.baseDir().isBlank()) {
            return platform;
        }

        try {
            return platform.resolve(Path.of(declaration.baseDir())).normalize();
        } catch (InvalidPathException ex) {
            throw scope.exception(ConfigError.INVALID_CONFIG_PATH, ex, configType.getName(), declaration.baseDir());
        }
    }

    public static void useConfigDir(Path directory) {
        CONFIG_DIR_OVERRIDE.set(directory == null ? null : directory.toAbsolutePath().normalize());
    }

    public Path baseDirectory() {
        return baseDirectory;
    }

    public ConfigType type() {
        return type;
    }

    public Optional<Path> activePath() {
        return Optional.ofNullable(currentPath());
    }

    public Path restartPath() {
        Path current = currentPath();
        return current != null ? current : pendingRestartPath;
    }

    public Path resolve() {
        Path file = currentPath();
        if (file != null && !file.equals(claimed.get())) {
            ownership.claim(configType, file, scope);
            releaseClaim(claimed.getAndSet(file));
        }

        return file;
    }

    public boolean isLocallyWritable() {
        if (closed) {
            return false;
        }

        return switch (type) {
            case CLIENT -> Platform.isClient();
            case WORLD -> worldPath.get() != null;
            case SERVER -> true;
        };
    }

    public Path currentPath() {
        if (closed) {
            return null;
        }

        if (type == ConfigType.WORLD) {
            return worldPath.get();
        }

        return isLocallyWritable() ? installationPath : null;
    }

    @SuppressWarnings("java:S1181")
    public boolean bindWorld(Path worldRoot) {
        if (closed || type != ConfigType.WORLD) {
            return false;
        }

        Path next = worldRoot == null ? null : LiteConfigPaths.root(worldRoot.toAbsolutePath().normalize());
        if (Objects.equals(worldDirectory.get(), next)) {
            return false;
        }

        releaseClaim(claimed.getAndSet(null));

        worldDirectory.set(next);
        worldPath.set(next == null ? null : next.resolve(relativePath));

        try {
            resolve();
        } catch (RuntimeException | Error failure) {
            worldDirectory.set(null);
            worldPath.set(null);
            throw failure;
        }

        return true;
    }

    public void close() {
        closed = true;
        releaseClaim(claimed.getAndSet(null));
        worldDirectory.set(null);
        worldPath.set(null);
    }

    private void releaseClaim(Path file) {
        if (file != null) {
            ownership.release(configType, file);
        }
    }

    private Path pathForConfig(Class<?> configType, Config config, Path base) {
        String extension = config.format().extension();
        Path directory = resolveDirectory(configType, config.path(), base);
        Path file = directory.resolve(normalizeFileName(configType, config.name(), extension)).normalize();

        if (!file.startsWith(base)) {
            throw invalidPath(configType, config.path());
        }

        return file;
    }

    private Path resolveDirectory(Class<?> configType, String declaredPath, Path root) {
        if (declaredPath.isBlank()) {
            return root;
        }

        Path relative = toPath(declaredPath, () -> invalidPath(configType, declaredPath));
        if (relative.isAbsolute()) {
            throw invalidPath(configType, declaredPath);
        }

        return root.resolve(relative).normalize();
    }

    private String normalizeFileName(Class<?> configType, String name, String extension) {
        if (name.isBlank() || containsPathSeparator(name) || name.equalsIgnoreCase(extension)) {
            throw invalidName(configType, name);
        }

        Path candidate = toPath(name, () -> invalidName(configType, name));
        if (candidate.isAbsolute() || candidate.getNameCount() != 1) {
            throw invalidName(configType, name);
        }

        return endsWith(name, extension) ? name : name + extension;
    }

    private Path toPath(String value, Supplier<LiteConfigException> onFailure) {
        try {
            return Path.of(value);
        } catch (InvalidPathException _) {
            throw onFailure.get();
        }
    }

    private boolean endsWith(String name, String extension) {
        int offset = name.length() - extension.length();
        return offset > 0 && name.regionMatches(true, offset, extension, 0, extension.length());
    }

    private boolean containsPathSeparator(String value) {
        return value.indexOf('/') >= 0 || value.indexOf('\\') >= 0;
    }

    private LiteConfigException invalidName(Class<?> configType, String name) {
        return scope.exception(ConfigError.INVALID_CONFIG_NAME, configType.getName(), name);
    }

    private LiteConfigException invalidPath(Class<?> configType, String path) {
        return scope.exception(ConfigError.INVALID_CONFIG_PATH, configType.getName(), path);
    }
}
