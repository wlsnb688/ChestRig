package com.wlsnb.arrowslot.client;

import com.wlsnb.arrowslot.ArrowSlotMod;
import com.wlsnb.arrowslot.ammo.AmmoSelection;
import com.wlsnb.arrowslot.compat.AuxHudIntegration;
import com.wlsnb.arrowslot.compat.ChestRigContentsTooltip;
import com.wlsnb.arrowslot.inventory.RigContentsTooltip;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterClientTooltipComponentFactoriesEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import com.wlsnb.arrowslot.equipment.AutoEatVisualState;
import com.wlsnb.arrowslot.equipment.CrossbowLoadVisualState;
import com.wlsnb.arrowslot.equipment.RigWeaponState;
import com.wlsnb.arrowslot.network.AutoEatVisualPayload;
import com.wlsnb.arrowslot.network.CrossbowLoadVisualPayload;
import com.wlsnb.arrowslot.network.SyncRigWeaponPayload;
import com.wlsnb.arrowslot.network.SyncSelectionPayload;
import net.minecraft.world.entity.player.Player;

@EventBusSubscriber(modid = ArrowSlotMod.MOD_ID, value = Dist.CLIENT)
public final class ClientModEvents {
    private ClientModEvents() {
    }

    @SubscribeEvent
    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToClient(
                SyncSelectionPayload.TYPE,
                SyncSelectionPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> ClientAmmoState.accept(payload))
        );
        registrar.playToClient(
                AutoEatVisualPayload.TYPE,
                AutoEatVisualPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    Player player = Minecraft.getInstance().player;
                    if (player == null) {
                        return;
                    }
                    if (payload.active()) {
                        AutoEatVisualState.start(player, payload.food(), payload.durationTicks());
                    } else {
                        AutoEatVisualState.stop(player);
                    }
                })
        );
        registrar.playToClient(
                CrossbowLoadVisualPayload.TYPE,
                CrossbowLoadVisualPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    Player player = Minecraft.getInstance().player;
                    if (player == null) {
                        return;
                    }
                    if (payload.active()) {
                        CrossbowLoadVisualState.start(player, payload.weapon(), payload.durationTicks());
                    } else {
                        CrossbowLoadVisualState.stop(player);
                    }
                })
        );
        registrar.playToClient(
                SyncRigWeaponPayload.TYPE,
                SyncRigWeaponPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    RigWeaponClientState.accept(payload);
                    Player player = Minecraft.getInstance().player;
                    if (player != null) {
                        RigWeaponState.applyClient(
                                player,
                                payload.active(),
                                payload.gMode(),
                                payload.index(),
                                payload.stack()
                        );
                    }
                })
        );
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        // Aux HUD is optional. The side chest rig counters are registered through its public
        // counter API, and the integration class is only loaded when that mod is installed.
        // A missing or incompatible Aux HUD must never break Chest Rig itself.
        if (ModList.get().isLoaded("auxhud")) {
            try {
                AuxHudIntegration.register();
            } catch (RuntimeException | LinkageError ignored) {
                // Counters stay absent on an incompatible Aux HUD; the rest of the mod works.
            }
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        // Opening a world also fires LoggingOut from Minecraft#disconnect, and the event
        // can carry a null player. Only clear per-player state when there is one.
        if (event.getPlayer() != null) {
            RigWeaponState.clear(event.getPlayer());
            AmmoSelection.clear(event.getPlayer());
            AutoEatVisualState.clear(event.getPlayer());
            CrossbowLoadVisualState.clear(event.getPlayer());
        }
        RigWeaponClientState.reset();
        // Clearing does not depend on the player, which can be null here.
        ClientAmmoState.clearAll();
    }

    @SubscribeEvent
    public static void registerTooltipComponents(RegisterClientTooltipComponentFactoriesEvent event) {
        event.register(RigContentsTooltip.class, ChestRigContentsTooltip::new);
    }

    @SubscribeEvent
    public static void registerKeyMappings(RegisterKeyMappingsEvent event) {
        KeyBindings.register(event);
    }

    @SubscribeEvent
    public static void registerGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAboveAll(
                ResourceLocation.fromNamespaceAndPath(ArrowSlotMod.MOD_ID, "ammo_hud"),
                AmmoHud::render
        );
        // The optional inventory/effects/armor/hands HUD lives in the separate Aux HUD mod.
        event.registerAboveAll(
                ResourceLocation.fromNamespaceAndPath(ArrowSlotMod.MOD_ID, "rig_weapon_hud"),
                (guiGraphics, deltaTracker) -> RigWeaponHud.render(guiGraphics)
        );
    }
}