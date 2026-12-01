package com.wlsnb.auxhud.api;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;

/**
 * Compile-time stand-in for the Aux HUD public counter interface.
 *
 * <p>Chest Rig only needs these signatures to compile its optional integration. At runtime the
 * real interfaces come from the Aux HUD jar, and the integration is only touched after a
 * {@code ModList} check. The build excludes this package from the mod jar, so these classes are
 * never shipped and never shadow Aux HUD's own classes.</p>
 *
 * <p>Keep this in sync with AuxHud's {@code API.md}.</p>
 */
public interface HudCounter {
    ResourceLocation id();

    default int order() {
        return 1000;
    }

    default boolean isVisible(Player player) {
        return true;
    }

    String text(Player player);

    void renderIcon(GuiGraphics graphics, Player player, int x, int y);
}
