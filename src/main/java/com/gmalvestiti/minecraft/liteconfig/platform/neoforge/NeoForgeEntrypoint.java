package com.gmalvestiti.minecraft.liteconfig.platform.neoforge;

//? if neoforge {
/*import com.gmalvestiti.minecraft.liteconfig.LiteConfigCommon;
import com.gmalvestiti.minecraft.liteconfig.platform.CommonServerPlatform;
import com.gmalvestiti.minecraft.liteconfig.internal.persistence.journal.JournalRecovery;
import com.gmalvestiti.minecraft.liteconfig.platform.Platform;
import com.gmalvestiti.minecraft.liteconfig.shared.LiteConfigPaths;
import com.gmalvestiti.minecraft.liteconfig.network.ClientConfigSync;
import com.gmalvestiti.minecraft.liteconfig.network.packet.ConfigSyncHandshakeS2CPacket;
import com.gmalvestiti.minecraft.liteconfig.network.packet.ConfigSyncRequestC2SPacket;
import com.gmalvestiti.minecraft.liteconfig.network.packet.ConfigSyncS2CPacket;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.minecraft.server.level.ServerPlayer;

@Mod(LiteConfigCommon.MOD_ID)
public class NeoForgeEntrypoint {

    public NeoForgeEntrypoint(IEventBus modEventBus) {
        JournalRecovery.recoverAll(LiteConfigPaths.root(Platform.getConfigDir()));

        modEventBus.addListener(NeoForgeEntrypoint::onRegisterPayload);

        NeoForge.EVENT_BUS.addListener(NeoForgeEntrypoint::onServerAboutToStart);
        NeoForge.EVENT_BUS.addListener(NeoForgeEntrypoint::onServerStarted);
        NeoForge.EVENT_BUS.addListener(NeoForgeEntrypoint::onServerStopped);
        NeoForge.EVENT_BUS.addListener(NeoForgeEntrypoint::onPlayerLoggedIn);
    }

    private static void onRegisterPayload(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(LiteConfigCommon.MOD_ID).optional();

        registrar.playToClient(
            ConfigSyncHandshakeS2CPacket.PAYLOAD_TYPE,
            ConfigSyncHandshakeS2CPacket.STREAM_CODEC,
            (payload, context) -> {
                if (ClientConfigSync.isCurrentConnection(context.connection())) {
                    ClientConfigSync.receiveHandshake(payload);
                }
            });

        registrar.playToServer(
            ConfigSyncRequestC2SPacket.PAYLOAD_TYPE,
            ConfigSyncRequestC2SPacket.STREAM_CODEC,
            (request, context) -> {
                ServerPlayer player = (ServerPlayer) context.player();
                CommonServerPlatform.syncRequested(player.level().getServer(), player, request);
            });

        registrar.playToClient(
            ConfigSyncS2CPacket.PAYLOAD_TYPE,
            ConfigSyncS2CPacket.STREAM_CODEC,
            (payload, context) -> {
                if (ClientConfigSync.isCurrentConnection(context.connection())) {
                    ClientConfigSync.receivePayload(payload);
                }
            });
    }

    private static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            CommonServerPlatform.playerJoined(player.level().getServer(), player);
        }
    }

    private static void onServerAboutToStart(ServerAboutToStartEvent event) {
        CommonServerPlatform.starting(new NeoForgeServerPlatform(event.getServer()));
    }

    private static void onServerStarted(ServerStartedEvent event) {
        CommonServerPlatform.started(event.getServer());
    }

    private static void onServerStopped(ServerStoppedEvent event) {
        CommonServerPlatform.stopped(event.getServer());
    }
}
*///?}
