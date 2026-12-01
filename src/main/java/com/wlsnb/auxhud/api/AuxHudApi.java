package com.wlsnb.auxhud.api;

import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * Compile-time stand-in for the Aux HUD public registration API.
 *
 * <p>See {@link HudCounter} for why this exists. This package is excluded from the mod jar, so
 * the real Aux HUD implementation is always the one loaded at runtime.</p>
 */
public final class AuxHudApi {
    public static final int API_VERSION = 1;

    private AuxHudApi() {
    }

    public static int apiVersion() {
        return API_VERSION;
    }

    public static void registerCounter(HudCounter counter) {
    }

    public static void unregisterCounter(ResourceLocation id) {
    }

    public static List<HudCounter> counters() {
        return List.of();
    }
}
