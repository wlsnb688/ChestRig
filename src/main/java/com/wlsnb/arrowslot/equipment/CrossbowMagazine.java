package com.wlsnb.arrowslot.equipment;

import com.wlsnb.arrowslot.ammo.AmmoSelection;
import com.wlsnb.arrowslot.ammo.AmmoSlots;
import com.wlsnb.arrowslot.inventory.ChestRig;
import com.wlsnb.arrowslot.network.ModNetwork;
import com.wlsnb.arrowslot.registry.ModDataComponents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ChargedProjectiles;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side crossbow magazine built on vanilla {@link ChargedProjectiles}.
 *
 * <p>Loaded projectiles are one stack each, all the same item/components. Vanilla's
 * charged-crossbow path already fires the whole list, so no custom shooting code is
 * needed for the magazine itself.</p>
 */
public final class CrossbowMagazine {
    private static final Map<UUID, ManualLoad> MANUAL_LOADS = new ConcurrentHashMap<>();

    private CrossbowMagazine() {
    }

    public static int loaded(ItemStack stack) {
        ChargedProjectiles charged = stack.get(DataComponents.CHARGED_PROJECTILES);
        return charged == null ? 0 : charged.getItems().size();
    }

    public static boolean isFull(ServerPlayer player, ItemStack stack) {
        int max = CrossbowEnchantments.maxLoaded(player, stack);
        return max <= 0 || loaded(stack) >= max;
    }

    public static boolean loadOne(ServerPlayer player, ItemStack stack, boolean dropIfFull) {
        if (!CrossbowEnchantments.isCrossbow(stack) || BrokenGear.isBroken(stack)) {
            return false;
        }
        CrossbowEnchantments.normalize(player, stack);
        if (CrossbowEnchantments.isInstantLoad(player, stack)) {
            return false;
        }

        int max = CrossbowEnchantments.maxLoaded(player, stack);
        if (max <= 0) {
            return false;
        }

        List<ItemStack> items = new ArrayList<>(loadedItems(stack));
        ItemStack next = AmmoSelection.peekSelected(player, stack);
        if (next.isEmpty()) {
            return false;
        }

        if (!items.isEmpty()) {
            boolean same = ItemStack.isSameItemSameComponents(items.get(0), next);
            if (items.size() >= max || !same) {
                if (!dropIfFull) {
                    return false;
                }
                dropLoaded(player, stack, items);
                items.clear();
            }
        }

        ItemStack loaded = AmmoSelection.consumeSelected(player, stack);
        if (loaded.isEmpty()) {
            return false;
        }

        items.add(loaded);
        setLoaded(stack, items);
        player.inventoryMenu.broadcastChanges();
        playLoadSound(player);
        return true;
    }

    public static void manualReload(ServerPlayer player) {
        manualReload(player, AmmoSlots.getHeldWeapon(player));
    }

    /**
     * Starts a reload for the given crossbow.
     *
     * <p>The caller passes the stack it actually used, so right-clicking the offhand crossbow
     * reloads that one instead of the main-hand crossbow. When that stack is the virtual rig
     * weapon the reload has to target the chestplate copy instead, because mutations to the
     * virtual stack are discarded on the next tick sync.</p>
     */
    public static void manualReload(ServerPlayer player, ItemStack weapon) {
        if (!CrossbowEnchantments.isCrossbow(weapon) || BrokenGear.isBroken(weapon)) {
            return;
        }
        if (player.isSpectator()) {
            return;
        }

        // A rig weapon is exposed through the player as a copy; work on the stored stack so the
        // magazine and any normalization actually reach the chestplate.
        ItemStack target = rigWeaponFor(player, weapon);
        CrossbowEnchantments.normalize(player, target);
        if (CrossbowEnchantments.isInstantLoad(player, target)
                || AmmoSelection.peekSelected(player, target).isEmpty()) {
            return;
        }
        if (!prepareManualReload(player, target)) {
            return;
        }
        player.inventoryMenu.broadcastChanges();

        if (player.isUsingItem() && !CrossbowEnchantments.isCrossbow(player.getUseItem())) {
            // Do not interrupt eating, drinking, shielding or another real item use.
            return;
        }
        if (player.isUsingItem()) {
            player.stopUsingItem();
        }
        UUID weaponId = ensureWeaponId(target);
        int charge = CrossbowItem.getChargeDuration(target, player);
        int interval = CrossbowEnchantments.loadInterval(player, target);
        MANUAL_LOADS.put(player.getUUID(), new ManualLoad(
                player.tickCount + charge, interval, weaponId));
        ModNetwork.syncCrossbowLoad(player, true, target, visualDuration(player, target));
        playLoadStartSound(player);
        player.setSprinting(false);
    }

    /**
     * Returns the chestplate copy of a virtually held rig crossbow, or the given stack
     * unchanged when it is a normal inventory item.
     */
    private static ItemStack rigWeaponFor(ServerPlayer player, ItemStack weapon) {
        int slot = rigWeaponSlot(player, weapon.get(ModDataComponents.WEAPON_ID.get()));
        return slot < 0 ? weapon : ChestRig.getWeapon(player, slot);
    }

    private static boolean prepareManualReload(ServerPlayer player, ItemStack stack) {
        List<ItemStack> items = new ArrayList<>(loadedItems(stack));
        ItemStack next = AmmoSelection.peekSelected(player, stack);
        if (next.isEmpty()) {
            return false;
        }
        int max = CrossbowEnchantments.maxLoaded(player, stack);
        if (!items.isEmpty() && (items.size() >= max
                || !ItemStack.isSameItemSameComponents(items.get(0), next))) {
            dropLoaded(player, stack, items);
        }
        return true;
    }

    private static UUID ensureWeaponId(ItemStack stack) {
        UUID id = stack.get(ModDataComponents.WEAPON_ID.get());
        if (id == null) {
            id = UUID.randomUUID();
            stack.set(ModDataComponents.WEAPON_ID.get(), id);
        }
        return id;
    }

    public static void stopReload(ServerPlayer player) {
        if (MANUAL_LOADS.remove(player.getUUID()) != null) {
            ModNetwork.syncCrossbowLoad(player, false, ItemStack.EMPTY, 0);
        }
        if (player.isUsingItem() && CrossbowEnchantments.isCrossbow(player.getUseItem())) {
            player.stopUsingItem();
        }
    }

    public static void clear(ServerPlayer player) {
        MANUAL_LOADS.remove(player.getUUID());
    }

    public static void tick(ServerPlayer player) {
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            CrossbowEnchantments.normalize(player, player.getInventory().getItem(i));
        }
        for (int i = 0; i < ChestRig.weaponSlots(player); i++) {
            ItemStack stack = ChestRig.getWeapon(player, i);
            if (CrossbowEnchantments.isCrossbow(stack)) {
                ItemStack before = stack.copy();
                CrossbowEnchantments.normalize(player, stack);
                if (!ItemStack.matches(before, stack)) {
                    ChestRig.setWeapon(player, i, stack);
                }
            }
        }
        tickManualLoad(player);
    }

    private static void tickManualLoad(ServerPlayer player) {
        UUID playerId = player.getUUID();
        ManualLoad manual = MANUAL_LOADS.get(playerId);
        if (manual == null) {
            return;
        }

        // Resolve the crossbow by the id recorded when the reload started. Re-reading the held
        // weapon would reload whichever crossbow happens to be in the main hand now, which can
        // differ from the one the player right-clicked (offhand crossbow, rig weapon).
        ItemStack weapon = AmmoSelection.findWeapon(player, manual.weaponId());
        UUID weaponId = weapon.get(ModDataComponents.WEAPON_ID.get());
        if (!CrossbowEnchantments.isCrossbow(weapon) || BrokenGear.isBroken(weapon)
                || CrossbowEnchantments.isInstantLoad(player, weapon)
                || weaponId == null || !weaponId.equals(manual.weaponId())
                || player.isUsingItem()) {
            endManualLoad(player, playerId);
            return;
        }

        player.setSprinting(false);
        if (player.tickCount < manual.nextLoadTick()) {
            return;
        }

        if (isFull(player, weapon) || !loadOne(player, weapon, false)) {
            endManualLoad(player, playerId);
            return;
        }
        // loadOne mutated the stack we resolved; a rig weapon was resolved as a copy, so push
        // the loaded magazine back into the chestplate.
        writeBack(player, manual.weaponId(), weapon);
        if (isFull(player, weapon) || AmmoSelection.peekSelected(player, weapon).isEmpty()) {
            endManualLoad(player, playerId);
        } else {
            MANUAL_LOADS.put(playerId, new ManualLoad(
                    player.tickCount + manual.interval(), manual.interval(), weaponId));
        }
    }

    /**
     * Pushes a mutated crossbow back to wherever it lives. Inventory stacks are mutated in
     * place already; a rig weapon was resolved as a copy, so it has to be written back.
     */
    private static void writeBack(ServerPlayer player, UUID weaponId, ItemStack weapon) {
        if (weaponId == null || weapon.isEmpty()) {
            return;
        }
        int slot = rigWeaponSlot(player, weaponId);
        if (slot >= 0) {
            ChestRig.trySetWeapon(player, slot, weapon);
        }
    }

    /** @return the rig weapon slot holding this weapon id, or {@code -1}. */
    private static int rigWeaponSlot(ServerPlayer player, UUID weaponId) {
        if (weaponId == null) {
            return -1;
        }
        for (int i = 0; i < ChestRig.weaponSlots(player); i++) {
            ItemStack stack = ChestRig.getWeapon(player, i);
            if (CrossbowEnchantments.isCrossbow(stack)
                    && weaponId.equals(stack.get(ModDataComponents.WEAPON_ID.get()))) {
                return i;
            }
        }
        return -1;
    }

    private static void endManualLoad(ServerPlayer player, UUID playerId) {
        if (MANUAL_LOADS.remove(playerId) != null) {
            ModNetwork.syncCrossbowLoad(player, false, ItemStack.EMPTY, 0);
        }
    }

    private static int visualDuration(ServerPlayer player, ItemStack stack) {
        int charge = CrossbowItem.getChargeDuration(stack, player);
        int interval = CrossbowEnchantments.loadInterval(player, stack);
        int max = Math.max(1, CrossbowEnchantments.maxLoaded(player, stack));
        return charge + interval * max + 5;
    }

    public static boolean shootInstant(ServerPlayer player, ItemStack stack, InteractionHand hand) {
        if (BrokenGear.isBroken(stack) || !CrossbowEnchantments.isInstantLoad(player, stack)) {
            return false;
        }
        clearLoaded(player, stack, true);
        ItemStack ammo = AmmoSelection.consumeSelected(player, stack);
        if (ammo.isEmpty()) {
            return false;
        }

        stack.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(List.of(ammo)));
        ((CrossbowItem) stack.getItem()).performShooting(
                player.level(), player, hand, stack, 3.15F, 1.0F, null);
        player.inventoryMenu.broadcastChanges();
        return true;
    }

    public static void clearLoaded(ServerPlayer player, ItemStack stack, boolean drop) {
        List<ItemStack> items = loadedItems(stack);
        if (items.isEmpty()) {
            return;
        }
        if (drop) {
            dropLoaded(player, stack, items);
        }
        stack.remove(DataComponents.CHARGED_PROJECTILES);
        player.inventoryMenu.broadcastChanges();
    }

    private static List<ItemStack> loadedItems(ItemStack stack) {
        ChargedProjectiles charged = stack.get(DataComponents.CHARGED_PROJECTILES);
        return charged == null ? List.of() : charged.getItems();
    }

    private static void setLoaded(ItemStack stack, List<ItemStack> items) {
        if (items.isEmpty()) {
            stack.remove(DataComponents.CHARGED_PROJECTILES);
        } else {
            stack.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(items));
        }
    }

    private static void dropLoaded(ServerPlayer player, ItemStack stack, List<ItemStack> items) {
        for (ItemStack item : items) {
            if (!item.isEmpty()) {
                player.drop(item.copyWithCount(1), false);
            }
        }
        stack.remove(DataComponents.CHARGED_PROJECTILES);
    }

    private record ManualLoad(int nextLoadTick, int interval, UUID weaponId) {
    }

    private static void playLoadStartSound(ServerPlayer player) {
        player.level().playSound(
                null,
                player,
                SoundEvents.CROSSBOW_LOADING_START.value(),
                SoundSource.PLAYERS,
                0.5F,
                1.0F
        );
    }

    private static void playLoadSound(ServerPlayer player) {
        player.level().playSound(
                null,
                player,
                SoundEvents.CROSSBOW_LOADING_END.value(),
                SoundSource.PLAYERS,
                1.0F,
                1.0F / (player.getRandom().nextFloat() * 0.5F + 1.0F) + 0.2F
        );
    }
}
