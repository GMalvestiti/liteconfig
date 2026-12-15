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
                /*//? if >=1.21.11 {
                return FMLEnvironment.getDist() == Dist.CLIENT;
                //?} else {
                /^return FMLEnvironment.dist == Dist.CLIENT;
                ^///?}
            *///?}
        } catch (IllegalStateException | NullPointerException unavailable) {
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
