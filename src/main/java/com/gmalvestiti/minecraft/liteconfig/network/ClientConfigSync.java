package com.gmalvestiti.minecraft.liteconfig.network;

import com.gmalvestiti.minecraft.liteconfig.LiteConfigCommon;
import com.gmalvestiti.minecraft.liteconfig.internal.sync.ClientSyncSession;
import com.gmalvestiti.minecraft.liteconfig.internal.sync.SyncedConfig;
import com.gmalvestiti.minecraft.liteconfig.network.packet.ConfigSyncHandshakeS2CPacket;
import com.gmalvestiti.minecraft.liteconfig.network.packet.ConfigSyncRequestC2SPacket;
import com.gmalvestiti.minecraft.liteconfig.network.packet.ConfigSyncS2CPacket;
import com.gmalvestiti.minecraft.liteconfig.platform.CommonClientPlatform;
import com.gmalvestiti.minecraft.liteconfig.platform.ConnectionType;
import com.gmalvestiti.minecraft.liteconfig.shared.TranslationKey;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static com.gmalvestiti.minecraft.liteconfig.network.ConfigSyncProtocol.ENTRIES_PER_PACKET;

public final class ClientConfigSync {

    private static final AtomicReference<CommonClientPlatform> PLATFORM = new AtomicReference<>();
    private static final AtomicReference<ClientSyncSession> SESSION = new AtomicReference<>();

    private ClientConfigSync() {}

    public static void bind(CommonClientPlatform platform) {
        PLATFORM.set(Objects.requireNonNull(platform, "platform"));
        ConfigSyncRegistry.bindClientRuntime(platform, ClientConfigSync::requestIfAdvertised);
    }

    public static boolean hasRemoteConnection() {
        return isRemote(PLATFORM.get());
    }

    public static boolean isCurrentConnection(Object connection) {
        CommonClientPlatform platform = PLATFORM.get();
        return connection != null && isRemote(platform) && platform.connectionToken() == connection;
    }

    public static String connectionIdentity() {
        CommonClientPlatform platform = Objects.requireNonNull(PLATFORM.get(), "client platform");
        String identity = Objects.requireNonNull(platform.connectionIdentity(), "connection identity");
        ClientSyncSession session = activeSession(platform);
        return session == null ? identity : session.connectionIdentity(identity);
    }

    public static void receiveHandshake(ConfigSyncHandshakeS2CPacket handshake) {
        ClientSyncSession session = ensureSession(handshake.serverId());
        try {
            session.acceptHandshake(handshake);
            synchronize(session, handshake.hashes(), handshake.joining());
        } catch (RuntimeException failure) {
            rejectHandshake(session, failure);
        }
    }

    public static ClientSyncResult receivePayload(ConfigSyncS2CPacket payload) {
        ClientSyncResult result = ensureSession(null).receive(payload);
        disconnect(result.disconnectReason());
        return result;
    }

    public static void resetClientConnection() {
        ClientSyncSession session = SESSION.get();
        if (session != null) {
            session.reset();
            SESSION.set(null);
        }
        ConfigSyncRegistry.values().forEach(SyncedConfig::clearRemote);
    }

    static void requestIfAdvertised(SyncedConfig<?> synced) {
        ClientSyncSession session = activeSession(PLATFORM.get());
        ClientSyncSession.ManifestEntry manifest = session == null ? null : session.advertised(synced.id());
        if (manifest == null) {
            return;
        }

        try {
            synchronize(session, Map.of(synced.id(), manifest.hash()), manifest.joining());
        } catch (RuntimeException failure) {
            rejectHandshake(session, failure);
        }
    }

    private static boolean isRemote(CommonClientPlatform platform) {
        return platform != null && platform.connectionType() == ConnectionType.REMOTE;
    }

    private static ClientSyncSession ensureSession(UUID serverId) {
        CommonClientPlatform platform = PLATFORM.get();
        Object connectionToken = platform == null ? null : platform.connectionToken();
        ClientSyncSession current = SESSION.get();
        if (current == null || !current.belongsTo(serverId, connectionToken)) {
            current = new ClientSyncSession(serverId, connectionToken, ConfigSyncRegistry::get);
            SESSION.set(current);
        }
        return current;
    }

    private static ClientSyncSession activeSession(CommonClientPlatform platform) {
        ClientSyncSession session = SESSION.get();
        return platform != null && session != null && session.belongsTo(null, platform.connectionToken())
            ? session
            : null;
    }

    private static void synchronize(
        ClientSyncSession session,
        Map<String, ConfigBytes> hashes,
        boolean joining
    ) {
        Map<String, ConfigBytes> matching = new LinkedHashMap<>();
        List<String> requested = new ArrayList<>();
        int matchingBytes = 0;

        for (Map.Entry<String, ConfigBytes> entry : hashes.entrySet()) {
            SyncedConfig<?> synced = ConfigSyncRegistry.get(entry.getKey());
            if (synced == null) {
                continue;
            }

            ConfigBytes payload = synced.payloadMatching(entry.getValue());
            if (payload == null) {
                requested.add(entry.getKey());
            } else {
                matchingBytes += payload.size();

                if (matchingBytes > ConfigSyncProtocol.MAX_TRANSACTION_BYTES) {
                    throw new IllegalArgumentException("Cached config sync exceeds transaction byte limit");
                }

                matching.put(entry.getKey(), payload);
            }
        }

        if (!matching.isEmpty()) {
            TranslationKey reason = session.applyCached(matching, joining).disconnectReason();
            if (reason != null) {
                disconnect(reason);
                return;
            }
        }

        request(requested, joining);
    }

    private static void request(List<String> configIds, boolean joining) {
        CommonClientPlatform platform = PLATFORM.get();
        if (platform == null) {
            return;
        }

        for (int start = 0; start < configIds.size(); start += ENTRIES_PER_PACKET) {
            int end = Math.min(configIds.size(), start + ENTRIES_PER_PACKET);
            platform.request(new ConfigSyncRequestC2SPacket(
                joining,
                new LinkedHashSet<>(configIds.subList(start, end))
            ));
        }
    }

    private static void rejectHandshake(ClientSyncSession session, RuntimeException failure) {
        session.clearPending();
        LiteConfigCommon.error("Failed to process config sync manifest", failure);
        disconnect(TranslationKey.SYNC_FAILED);
    }

    private static void disconnect(TranslationKey reason) {
        CommonClientPlatform platform = PLATFORM.get();
        if (reason != null && platform != null) {
            platform.disconnect(reason);
        }
    }
}
