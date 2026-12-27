package com.gmalvestiti.minecraft.liteconfig.platform.fabric;

//? if fabric {
import com.gmalvestiti.minecraft.liteconfig.platform.CommonServerPlatform;
import com.gmalvestiti.minecraft.liteconfig.internal.persistence.journal.JournalRecovery;
import com.gmalvestiti.minecraft.liteconfig.platform.Platform;
import com.gmalvestiti.minecraft.liteconfig.shared.LiteConfigPaths;
import com.gmalvestiti.minecraft.liteconfig.network.packet.ConfigSyncHandshakeS2CPacket;
import com.gmalvestiti.minecraft.liteconfig.network.packet.ConfigSyncRequestC2SPacket;
import com.gmalvestiti.minecraft.liteconfig.network.packet.ConfigSyncS2CPacket;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

public class FabricEntrypoint implements ModInitializer {

    @Override
    public void onInitialize() {
        JournalRecovery.recoverAll(LiteConfigPaths.root(Platform.getConfigDir()));

        PayloadTypeRegistry.clientboundPlay().register(
            ConfigSyncHandshakeS2CPacket.PAYLOAD_TYPE, ConfigSyncHandshakeS2CPacket.STREAM_CODEC);

        PayloadTypeRegistry.serverboundPlay().register(
            ConfigSyncRequestC2SPacket.PAYLOAD_TYPE, ConfigSyncRequestC2SPacket.STREAM_CODEC);

        PayloadTypeRegistry.clientboundPlay().register(
            ConfigSyncS2CPacket.PAYLOAD_TYPE, ConfigSyncS2CPacket.STREAM_CODEC);

        ServerPlayNetworking.registerGlobalReceiver(ConfigSyncRequestC2SPacket.PAYLOAD_TYPE,
            (request, context) -> CommonServerPlatform.syncRequested(context.server(), context.player(), request));

        ServerLifecycleEvents.SERVER_STARTING.register(
            server -> CommonServerPlatform.starting(new FabricServerPlatform(server)));

        ServerLifecycleEvents.SERVER_STARTED.register(CommonServerPlatform::started);

        ServerLifecycleEvents.SERVER_STOPPED.register(CommonServerPlatform::stopped);

        ServerPlayConnectionEvents.JOIN.register(
            (handler, sender, server) -> CommonServerPlatform.playerJoined(server, handler.getPlayer()));
    }
}
//?}
