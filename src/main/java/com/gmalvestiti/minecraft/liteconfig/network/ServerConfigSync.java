package com.gmalvestiti.minecraft.liteconfig.network;

import com.gmalvestiti.minecraft.liteconfig.LiteConfigCommon;
import com.gmalvestiti.minecraft.liteconfig.internal.sync.SyncedConfig;
import com.gmalvestiti.minecraft.liteconfig.network.packet.ConfigSyncHandshakeS2CPacket;
import com.gmalvestiti.minecraft.liteconfig.network.packet.ConfigSyncRequestC2SPacket;
import com.gmalvestiti.minecraft.liteconfig.network.packet.ConfigSyncS2CPacket;
import com.gmalvestiti.minecraft.liteconfig.platform.CommonServerPlatform;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;

public final class ServerConfigSync {

    private static final AtomicLong NEXT_TRANSACTION_ID = new AtomicLong();

    private ServerConfigSync() {}

    public static boolean isCurrent(CommonServerPlatform platform) {
        return CommonServerPlatform.current() == platform;
    }

    public static boolean isCurrentServer(Object server) {
        CommonServerPlatform platform = CommonServerPlatform.current();
        return platform != null && platform.identity() == server;
    }

    static Executor serverMainThreadExecutor() {
        return CommonServerPlatform.current();
    }

    public static void refreshManifest() {
        CommonServerPlatform platform = CommonServerPlatform.current();
        if (platform != null) {
            platform.announce(() -> handshake(platform, ConfigSyncRegistry.localValues(), false));
        }
    }

    static void announce(SyncedConfig<?> synced) {
        CommonServerPlatform platform = CommonServerPlatform.current();
        if (platform != null) {
            platform.announce(() -> handshake(platform, List.of(synced), false));
        }
    }

    public static List<ConfigSyncHandshakeS2CPacket> beginHandshake(boolean joining) {
        CommonServerPlatform platform = CommonServerPlatform.current();
        return platform == null
            ? List.of()
            : handshake(platform, ConfigSyncRegistry.localValues(), joining);
    }

    public static List<ConfigSyncS2CPacket> requestedPayloads(ConfigSyncRequestC2SPacket request) {
        Map<String, ConfigBytes> configs = new TreeMap<>();
        for (String id : request.configIds()) {
            SyncedConfig<?> synced = ConfigSyncRegistry.get(id);
            if (synced != null && synced.ready() && synced.locallyActive()) {
                configs.put(id, synced.cachedSnapshot().data());
            }
        }

        return packets(configs, request.joining());
    }

    static void scheduleBroadcast(SyncedConfig<?> synced) {
        CommonServerPlatform platform = CommonServerPlatform.current();
        if (platform == null || !synced.locallyActive()) {
            return;
        }

        String syncId = synced.id();
        WeakReference<SyncedConfig<?>> reference = new WeakReference<>(synced);
        platform.broadcast(() -> {
            SyncedConfig<?> current = reference.get();
            if (current == null || ConfigSyncRegistry.get(syncId) != current || !current.locallyActive()) {
                return List.of();
            }

            try {
                return changedSnapshotPackets(current);
            } catch (RuntimeException failure) {
                LiteConfigCommon.error("Failed to build config sync update for " + syncId, failure);
                return List.of();
            }
        });
    }

    private static List<ConfigSyncHandshakeS2CPacket> handshake(
        CommonServerPlatform platform,
        List<SyncedConfig<?>> roots,
        boolean joining
    ) {
        Map<String, ConfigBytes> hashes = new TreeMap<>();
        for (SyncedConfig<?> synced : roots) {
            if (synced.ready() && synced.locallyActive()) {
                hashes.put(synced.id(), synced.cachedSnapshot().hash());
            }
        }

        if (hashes.isEmpty()) {
            return List.of();
        }

        UUID serverId = platform.serverId();
        List<ConfigSyncHandshakeS2CPacket> packets = new ArrayList<>();
        for (Map<String, ConfigBytes> batch : ConfigPayloads.batches(hashes)) {
            packets.add(new ConfigSyncHandshakeS2CPacket(joining, serverId, batch));
        }
        return packets;
    }

    private static List<ConfigSyncS2CPacket> changedSnapshotPackets(SyncedConfig<?> synced) {
        SyncedConfig.Snapshot snapshot = synced.changedSnapshot();
        return snapshot == null ? List.of() : packets(Map.of(synced.id(), snapshot.data()), false);
    }

    private static List<ConfigSyncS2CPacket> packets(Map<String, ConfigBytes> configs, boolean joining) {
        if (configs.isEmpty()) {
            return List.of();
        }

        List<Map<String, ConfigBytes>> batches = ConfigPayloads.batches(configs);
        if (batches.size() > ConfigSyncProtocol.MAX_TRANSACTION_PACKETS) {
            IllegalArgumentException failure = new IllegalArgumentException(
                "Config sync transaction exceeds " + ConfigSyncProtocol.MAX_TRANSACTION_PACKETS + " packets");
            LiteConfigCommon.error("Failed to build config sync transaction", failure);
            throw failure;
        }

        long transactionId = NEXT_TRANSACTION_ID.getAndIncrement();
        List<ConfigSyncS2CPacket> packets = new ArrayList<>(batches.size());
        for (int index = 0; index < batches.size(); index++) {
            packets.add(new ConfigSyncS2CPacket(
                transactionId, index == batches.size() - 1, joining, batches.get(index)));
        }
        return packets;
    }
}
