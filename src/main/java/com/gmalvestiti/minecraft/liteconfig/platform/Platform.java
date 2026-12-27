package com.gmalvestiti.minecraft.liteconfig.platform;

//? if fabric {
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.api.EnvType;
//?} elif neoforge {
/*import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.api.distmarker.Dist;
*///?}

import java.nio.file.Path;

public final class Platform {

    private Platform() {}

    public static boolean isClient() {
        try {
            //? if fabric {
            return FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT;
            //?} elif neoforge {
            /*return FMLEnvironment.getDist() == Dist.CLIENT;
            *///?}
        } catch (IllegalStateException | NullPointerException _) {
            return false;
        }
    }

    public static Path getConfigDir() {
        //? if fabric {
        return FabricLoader.getInstance().getConfigDir();
        //?} elif neoforge {
        /*return FMLPaths.CONFIGDIR.get();
        *///?}
    }
}
