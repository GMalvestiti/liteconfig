package com.gmalvestiti.minecraft.liteconfig.internal.sync;

import com.gmalvestiti.minecraft.liteconfig.network.ClientSyncResult;
import com.gmalvestiti.minecraft.liteconfig.network.ConfigBytes;
import com.gmalvestiti.minecraft.liteconfig.network.ConfigSyncProtocol;
import com.gmalvestiti.minecraft.liteconfig.network.packet.ConfigSyncHandshakeS2CPacket;
import com.gmalvestiti.minecraft.liteconfig.network.packet.ConfigSyncS2CPacket;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

public final class ClientSyncSession {

    private final Object connectionToken;
    private final Map<String, ManifestEntry> hashes = new HashMap<>();
    private final ConfigSyncTransactions transactions;
    private UUID serverId;

    public ClientSyncSession(
        UUID serverId,
        Object connectionToken,
        Function<String, SyncedConfig<?>> lookup
    ) {
        this.serverId = serverId;
        this.connectionToken = connectionToken;
        this.transactions = new ConfigSyncTransactions(lookup);
    }

    public boolean belongsTo(UUID expectedServerId, Object expectedConnectionToken) {
        return connectionToken == expectedConnectionToken
            && (serverId == null || expectedServerId == null || serverId.equals(expectedServerId));
    }

    public void acceptHandshake(ConfigSyncHandshakeS2CPacket handshake) {
        serverId = handshake.serverId();
        for (Map.Entry<String, ConfigBytes> entry : handshake.hashes().entrySet()) {
            if (!hashes.containsKey(entry.getKey())
                && hashes.size() == ConfigSyncProtocol.MAX_MANIFEST_ENTRIES) {
                throw new IllegalArgumentException("Config sync manifest exceeds connection entry limit");
            }
            hashes.put(entry.getKey(), new ManifestEntry(entry.getValue(), handshake.joining()));
        }
    }

    public ManifestEntry advertised(String configId) {
        return hashes.get(configId);
    }

    public ClientSyncResult receive(ConfigSyncS2CPacket payload) {
        return transactions.receive(payload);
    }

    public ClientSyncResult applyCached(Map<String, ConfigBytes> configs, boolean joining) {
        return transactions.receiveCached(configs, joining);
    }

    public String connectionIdentity(String fallbackIdentity) {
        return serverId == null ? fallbackIdentity : serverId.toString();
    }

    public void clearPending() {
        hashes.clear();
        transactions.clear();
    }

    public void reset() {
        clearPending();
        serverId = null;
    }

    public record ManifestEntry(ConfigBytes hash, boolean joining) {}
}
