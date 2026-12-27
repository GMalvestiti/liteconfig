package com.gmalvestiti.minecraft.liteconfig.platform.neoforge;

//? if neoforge {
/*import com.gmalvestiti.minecraft.liteconfig.LiteConfigCommon;
import com.gmalvestiti.minecraft.liteconfig.network.ClientConfigSync;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.lifecycle.ClientStartedEvent;

import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.minecraft.client.Minecraft;

@Mod(value = LiteConfigCommon.MOD_ID, dist = Dist.CLIENT)
public class NeoForgeClientEntrypoint {

    public NeoForgeClientEntrypoint(IEventBus modEventBus) {
        NeoForge.EVENT_BUS.addListener(NeoForgeClientEntrypoint::onClientStarted);
        NeoForge.EVENT_BUS.addListener(NeoForgeClientEntrypoint::onLoggingOut);
    }

    private static void onClientStarted(ClientStartedEvent event) {
        initializeClient(event.getClient());
    }

    private static void initializeClient(Minecraft client) {
        ClientConfigSync.bind(new NeoForgeClientPlatform(client));
    }

    private static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientConfigSync.resetClientConnection();
    }
}
*///?}
