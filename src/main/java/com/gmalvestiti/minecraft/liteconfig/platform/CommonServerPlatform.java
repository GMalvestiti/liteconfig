package com.gmalvestiti.minecraft.liteconfig.platform;

import com.gmalvestiti.minecraft.liteconfig.network.ServerConfigSync;
import com.gmalvestiti.minecraft.liteconfig.network.ConfigSyncRegistry;
import com.gmalvestiti.minecraft.liteconfig.network.packet.ConfigSyncHandshakeS2CPacket;
import com.gmalvestiti.minecraft.liteconfig.network.packet.ConfigSyncRequestC2SPacket;
import com.gmalvestiti.minecraft.liteconfig.network.packet.ConfigSyncS2CPacket;
import com.gmalvestiti.minecraft.liteconfig.internal.persistence.ServerIdStore;
import com.gmalvestiti.minecraft.liteconfig.registry.ConfigRegistry;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

public abstract class CommonServerPlatform implements Executor {

    private static final AtomicReference<CommonServerPlatform> CURRENT = new AtomicReference<>();

    private final MinecraftServer server;
    private volatile boolean ready;
    private volatile UUID serverId;

    protected CommonServerPlatform(MinecraftServer server) {
        this.server = Objects.requireNonNull(server, "server");
    }

    public static synchronized void starting(CommonServerPlatform platform) {
        Objects.requireNonNull(platform, "platform").ready = false;
        CURRENT.set(platform);
        ConfigRegistry.activateWorld(platform.server.getWorldPath(LevelResource.ROOT));
    }

    public static synchronized void started(MinecraftServer server) {
        CommonServerPlatform platform = CURRENT.get();
        if (platform != null && platform.server == server) {
            bind(platform);
        }
    }

    public static synchronized boolean stopped(MinecraftServer server) {
        if (!unbind(server)) {
            return false;
        }
        ConfigRegistry.deactivateWorld();
        return true;
    }

    public static synchronized void bind(CommonServerPlatform platform) {
        Objects.requireNonNull(platform, "platform").ready = true;
        CURRENT.set(platform);
        ConfigSyncRegistry.activate();
    }

    public static synchronized boolean unbind(Object identity) {
        CommonServerPlatform platform = CURRENT.get();
        if (platform == null || platform.identity() != identity) {
            return false;
        }
        platform.ready = false;
        CURRENT.set(null);
        return true;
    }

    public static CommonServerPlatform current() {
        CommonServerPlatform platform = CURRENT.get();
        return platform != null && platform.ready ? platform : null;
    }

    public static void playerJoined(MinecraftServer server, ServerPlayer player) {
        CommonServerPlatform platform = currentPlatform(server);
        if (platform != null && platform.canSend(player, ConfigSyncHandshakeS2CPacket.PAYLOAD_TYPE)) {
            platform.sendAll(player, ServerConfigSync.beginHandshake(true));
        }
    }

    public static void syncRequested(MinecraftServer server, ServerPlayer player, ConfigSyncRequestC2SPacket request) {
        CommonServerPlatform platform = currentPlatform(server);
        if (platform != null && platform.canSend(player, ConfigSyncS2CPacket.PAYLOAD_TYPE)) {
            platform.sendAll(player, ServerConfigSync.requestedPayloads(request));
        }
    }

    private static CommonServerPlatform currentPlatform(MinecraftServer server) {
        CommonServerPlatform platform = current();
        return platform != null && platform.identity() == server ? platform : null;
    }

    public Object identity() {
        return server;
    }

    @Override
    public void execute(Runnable task) {
        if (ServerConfigSync.isCurrent(this)) {
            server.execute(() -> {
                if (ServerConfigSync.isCurrent(this)) {
                    task.run();
                }
            });
        }
    }

    public void broadcast(Supplier<List<ConfigSyncS2CPacket>> packets) {
        sendToRecipients(ConfigSyncS2CPacket.PAYLOAD_TYPE, packets);
    }

    public void announce(Supplier<List<ConfigSyncHandshakeS2CPacket>> packets) {
        sendToRecipients(ConfigSyncHandshakeS2CPacket.PAYLOAD_TYPE, packets);
    }

    public UUID serverId() {
        UUID id = serverId;

        if (id == null) {
            synchronized (this) {
                id = serverId;
                if (id == null) {
                    id = ServerIdStore.load(server.getWorldPath(LevelResource.ROOT));
                    serverId = id;
                }
            }
        }

        return id;
    }

    private void sendToRecipients(CustomPacketPayload.Type<?> type, Supplier<? extends List<? extends CustomPacketPayload>> packets) {
        execute(() -> {
            List<ServerPlayer> players = server.getPlayerList().getPlayers().stream()
                .filter(player -> canSend(player, type))
                .toList();

            if (players.isEmpty()) {
                return;
            }

            List<? extends CustomPacketPayload> payloads = packets.get();
            players.forEach(player -> sendAll(player, payloads));
        });
    }

    private void sendAll(ServerPlayer player, List<? extends CustomPacketPayload> payloads) {
        payloads.forEach(packet -> send(player, packet));
    }

    protected abstract boolean canSend(ServerPlayer player, CustomPacketPayload.Type<?> type);

    protected abstract void send(ServerPlayer player, CustomPacketPayload packet);
}
