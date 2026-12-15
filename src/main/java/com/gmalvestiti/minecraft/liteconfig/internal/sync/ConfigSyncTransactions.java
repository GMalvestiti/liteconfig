package com.gmalvestiti.minecraft.liteconfig.internal.sync;

import com.gmalvestiti.minecraft.liteconfig.LiteConfigCommon;
import com.gmalvestiti.minecraft.liteconfig.network.ClientSyncResult;
import com.gmalvestiti.minecraft.liteconfig.network.ConfigBytes;
import com.gmalvestiti.minecraft.liteconfig.network.ConfigSyncProtocol;
import com.gmalvestiti.minecraft.liteconfig.network.packet.ConfigSyncS2CPacket;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

public final class ConfigSyncTransactions {

    private final Function<String, SyncedConfig<?>> lookup;
    private final Map<Long, PendingTransaction> pending = new HashMap<>();
    private int pendingBytes;
    private int pendingEntries;

    public ConfigSyncTransactions(Function<String, SyncedConfig<?>> lookup) {
        this.lookup = lookup;
    }

    public ClientSyncResult receiveCached(Map<String, ConfigBytes> configs, boolean joining) {
        try {
            validatePayloads(configs, "Cached config sync");
            return RemoteSyncTransaction.apply(lookup, configs, joining);
        } catch (RuntimeException failure) {
            clear();
            LiteConfigCommon.error("Failed to receive cached config sync transaction", failure);
            return ClientSyncResult.failed();
        }
    }

    public ClientSyncResult receive(ConfigSyncS2CPacket packet) {
        try {
            PendingTransaction transaction = pending(packet);
            long bytes = validatePayloads(packet.configs(), "Config sync");

            if (transaction == null && packet.last()) {
                return RemoteSyncTransaction.apply(lookup, packet.configs(), packet.joining());
            }

            if (transaction == null) {
                transaction = open(packet);
            }

            accumulate(transaction, packet, bytes);

            if (!packet.last()) {
                return ClientSyncResult.pending();
            }

            return complete(packet, transaction);
        } catch (RuntimeException failure) {
            clear();
            LiteConfigCommon.error("Failed to receive config sync transaction", failure);
            return ClientSyncResult.failed();
        }
    }

    private PendingTransaction pending(ConfigSyncS2CPacket packet) {
        PendingTransaction transaction = pending.get(packet.transactionId());
        if (transaction == null && pending.size() >= ConfigSyncProtocol.MAX_PENDING_TRANSACTIONS) {
            throw new IllegalArgumentException("Too many pending config sync transactions");
        }
        return transaction;
    }

    private PendingTransaction open(ConfigSyncS2CPacket packet) {
        PendingTransaction transaction = new PendingTransaction(packet.joining());
        pending.put(packet.transactionId(), transaction);
        return transaction;
    }

    private long validatePayloads(Map<String, ConfigBytes> configs, String label) {
        if ((long) pendingEntries + configs.size() > ConfigSyncProtocol.MAX_TRANSACTION_ENTRIES) {
            throw new IllegalArgumentException(label + " transaction exceeds pending entry limit");
        }

        long bytes = 0;
        for (Map.Entry<String, ConfigBytes> entry : configs.entrySet()) {
            ConfigSyncProtocol.validateId(entry.getKey());
            ConfigBytes value = entry.getValue();
            if (value.size() > ConfigSyncProtocol.MAX_CONFIG_BYTES) {
                throw new IllegalArgumentException(label + " payload exceeds config byte limit");
            }
            bytes += value.size();
        }

        if ((long) pendingBytes + bytes > ConfigSyncProtocol.MAX_TRANSACTION_BYTES) {
            throw new IllegalArgumentException(label + " transaction exceeds pending byte limit");
        }
        return bytes;
    }

    private void accumulate(
        PendingTransaction transaction, ConfigSyncS2CPacket packet, long bytes
    ) {
        if (transaction.joining != packet.joining()) {
            throw new IllegalArgumentException("Inconsistent join flag in config sync transaction");
        }

        if (++transaction.packetCount > ConfigSyncProtocol.MAX_TRANSACTION_PACKETS) {
            throw new IllegalArgumentException("Config sync transaction exceeds packet limit");
        }

        for (Map.Entry<String, ConfigBytes> entry : packet.configs().entrySet()) {
            if (transaction.configs.putIfAbsent(entry.getKey(), entry.getValue()) != null) {
                throw new IllegalArgumentException("Duplicate config sync id " + entry.getKey());
            }
        }

        transaction.bytes += (int) bytes;
        pendingBytes += (int) bytes;
        pendingEntries += packet.configs().size();
    }

    private ClientSyncResult complete(ConfigSyncS2CPacket packet, PendingTransaction transaction) {
        pending.remove(packet.transactionId());
        pendingBytes -= transaction.bytes;
        pendingEntries -= transaction.configs.size();
        return RemoteSyncTransaction.apply(lookup, transaction.configs, transaction.joining);
    }

    public void clear() {
        pending.clear();
        pendingBytes = 0;
        pendingEntries = 0;
    }

    private static final class PendingTransaction {

        private final Map<String, ConfigBytes> configs = new LinkedHashMap<>();
        private final boolean joining;
        private int packetCount;
        private int bytes;

        private PendingTransaction(boolean joining) {
            this.joining = joining;
        }
    }
}
