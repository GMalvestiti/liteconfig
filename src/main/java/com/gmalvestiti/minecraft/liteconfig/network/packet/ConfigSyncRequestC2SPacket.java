package com.gmalvestiti.minecraft.liteconfig.network.packet;

import com.gmalvestiti.minecraft.liteconfig.LiteConfigCommon;
import com.gmalvestiti.minecraft.liteconfig.network.ConfigPayloads;
import com.gmalvestiti.minecraft.liteconfig.network.ConfigSyncProtocol;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.Set;

public record ConfigSyncRequestC2SPacket(
    boolean joining,
    Set<String> configIds
) implements CustomPacketPayload {

    public ConfigSyncRequestC2SPacket {
        configIds = ConfigPayloads.immutableIds(configIds);
    }

    public static final Identifier ID = Identifier.fromNamespaceAndPath(LiteConfigCommon.MOD_ID, "config_sync_request");

    public static final Type<ConfigSyncRequestC2SPacket> PAYLOAD_TYPE = new Type<>(ID);

    public static final StreamCodec<ByteBuf, ConfigSyncRequestC2SPacket> STREAM_CODEC =
        StreamCodec.of(ConfigSyncRequestC2SPacket::encode, ConfigSyncRequestC2SPacket::decode);

    private static void encode(ByteBuf buffer, ConfigSyncRequestC2SPacket payload) {
        buffer.writeBoolean(payload.joining);
        ConfigPayloads.encodeIds(buffer, payload.configIds);
    }

    private static ConfigSyncRequestC2SPacket decode(ByteBuf buffer) {
        ConfigSyncProtocol.requireReadable(buffer, 1, "join flag");
        boolean joining = buffer.readBoolean();
        return new ConfigSyncRequestC2SPacket(joining, ConfigPayloads.decodeIds(buffer));
    }

    @Override
    @SuppressWarnings("NullableProblems")
    public Type<? extends CustomPacketPayload> type() {
        return PAYLOAD_TYPE;
    }
}
