package com.wlsnb.arrowslot.compat;

import com.wlsnb.arrowslot.ArrowSlotMod;
import com.wlsnb.arrowslot.inventory.ChestRig;
import com.wlsnb.auxhud.api.AuxHudApi;
import com.wlsnb.auxhud.api.HudCounter;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.ModList;

/**
 * Optional Aux HUD integration: the chest rig arrow and food counters, registered through
 * Aux HUD's public counter API.
 *
 * <p>Aux HUD is an optional dependency. This class references Aux HUD API types, so it must
 * only be loaded when Aux HUD is installed; {@code ClientModEvents} checks {@code ModList}
 * before calling {@link #register()}. Without Aux HUD, Chest Rig keeps working normally and
 * simply does not show the side counters.</p>
 */
public final class AuxHudIntegration {
    private static final int ARROW_ORDER = 100;
    private static final int FOOD_ORDER = 110;

    private static final ResourceLocation ARROW_ID = id("chest_rig_arrows");
    private static final ResourceLocation FOOD_ID = id("chest_rig_food");

    private static final ResourceLocation EMPTY_ARROW = itemTexture("empty_slot_arrow");
    private static final ResourceLocation EMPTY_BREAD = itemTexture("empty_slot_bread");
    private static final ResourceLocation EMPTY_DRUMSTICK = itemTexture("empty_slot_drumstick");

    private AuxHudIntegration() {
    }

    /** Registers both counters. Must only be called when the Aux HUD mod is loaded. */
    public static void register() {
        AuxHudApi.registerCounter(new ArrowCounter());
        AuxHudApi.registerCounter(new FoodCounter());
    }

    private static boolean appleSkinLoaded() {
        return ModList.get().isLoaded("appleskin");
    }

    private static void drawEmpty(GuiGraphics graphics, ResourceLocation texture, int x, int y) {
        graphics.blit(texture, x, y, 0.0F, 0.0F, 16, 16, 16, 16);
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(ArrowSlotMod.MOD_ID, path);
    }

    private static ResourceLocation itemTexture(String name) {
        return ResourceLocation.fromNamespaceAndPath(ArrowSlotMod.MOD_ID, "textures/item/" + name + ".png");
    }

    /**
     * Arrows stored in the equipped chest rig. The icon switches to an empty-slot marker when
     * the rig holds no arrows, matching the pre-split HUD.
     */
    private static final class ArrowCounter implements HudCounter {
        @Override
        public ResourceLocation id() {
            return ARROW_ID;
        }

        @Override
        public int order() {
            return ARROW_ORDER;
        }

        @Override
        public String text(Player player) {
            return Integer.toString(ChestRig.totalArrows(player));
        }

        @Override
        public void renderIcon(GuiGraphics graphics, Player player, int x, int y) {
            if (ChestRig.totalArrows(player) > 0) {
                graphics.renderItem(new ItemStack(Items.ARROW), x, y);
            } else {
                drawEmpty(graphics, EMPTY_ARROW, x, y);
            }
        }
    }

    /**
     * Food stored in the equipped chest rig. With AppleSkin installed the value is the total
     * nutrition and the icon is a cooked chicken, otherwise the item count and bread are
     * used, matching the pre-split HUD.
     */
    private static final class FoodCounter implements HudCounter {
        @Override
        public ResourceLocation id() {
            return FOOD_ID;
        }

        @Override
        public int order() {
            return FOOD_ORDER;
        }

        @Override
        public String text(Player player) {
            int foodItems = ChestRig.totalFoodItems(player);
            return Integer.toString(appleSkinLoaded() ? ChestRig.totalFoodNutrition(player) : foodItems);
        }

        @Override
        public void renderIcon(GuiGraphics graphics, Player player, int x, int y) {
            boolean hasFood = ChestRig.totalFoodItems(player) > 0;
            if (appleSkinLoaded()) {
                if (hasFood) {
                    graphics.renderItem(new ItemStack(Items.COOKED_CHICKEN), x, y);
                } else {
                    drawEmpty(graphics, EMPTY_DRUMSTICK, x, y);
                }
            } else {
                if (hasFood) {
                    graphics.renderItem(new ItemStack(Items.BREAD), x, y);
                } else {
                    drawEmpty(graphics, EMPTY_BREAD, x, y);
                }
            }
        }
    }
}
