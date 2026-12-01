package com.wlsnb.arrowslot.equipment;

import com.wlsnb.arrowslot.inventory.ChestRig;
import com.wlsnb.arrowslot.util.PlayerKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Common held-item state for a chest-rig weapon.
 *
 * <p>The selected rig weapon is exposed through {@link Player#getItemBySlot} without
 * moving it out of the chest rig. That keeps the real hotbar stack untouched while the
 * player still attacks, mines, uses items and renders with the rig weapon.</p>
 *
 * <p>The server keeps the authoritative {@link #held(Player)} stack and writes changes
 * back to the chestplate. The client receives the same stack in the sync payload, so
 * item use and rendering have a stable object to work with.</p>
 */
public final class RigWeaponState {
    // The client and integrated-server players have the same UUID and usually the same
    // entity id, so the key must include the logical side as well.
    private static final Map<PlayerKey, State> STATES = new ConcurrentHashMap<>();

    private RigWeaponState() {
    }

    public static boolean isActive(Player player) {
        State state = STATES.get(PlayerKey.of(player));
        return state != null && state.active;
    }

    public static boolean isGMode(Player player) {
        State state = STATES.get(PlayerKey.of(player));
        return state != null && state.active && state.gMode;
    }

    public static int index(Player player) {
        State state = STATES.get(PlayerKey.of(player));
        return state == null ? 0 : state.index;
    }

    public static int hotbarSlot(Player player) {
        State state = STATES.get(PlayerKey.of(player));
        return state == null ? -1 : state.hotbarSlot;
    }

    public static ItemStack held(Player player) {
        State state = STATES.get(PlayerKey.of(player));
        return state != null && state.active ? state.held : ItemStack.EMPTY;
    }

    /** True while the selected rig slot is deliberately empty, e.g. after throwing a trident. */
    public static boolean isPending(Player player) {
        State state = STATES.get(PlayerKey.of(player));
        return state != null && state.active && state.pendingEmpty;
    }

    public static void activate(Player player, int index, boolean gMode, int hotbarSlot, ItemStack stack) {
        State state = state(player);
        state.active = true;
        state.pendingEmpty = false;
        state.gMode = gMode;
        state.index = index;
        state.hotbarSlot = hotbarSlot;
        state.held = stack.isEmpty() ? ItemStack.EMPTY : stack.copy();
        state.lastSaved = state.held.copy();
    }

    /**
     * Keeps the rig slot selected with an empty hand. Used after throwing the trident from
     * that slot, so the main hand does not jump back to the hotbar until G or a hotbar
     * change ends the selection.
     */
    public static void holdEmpty(Player player, int index) {
        State state = state(player);
        state.active = true;
        state.pendingEmpty = true;
        state.index = index;
        state.held = ItemStack.EMPTY;
        state.lastSaved = ItemStack.EMPTY;
    }

    /** Applies a server sync packet to a client player. */
    public static void applyClient(Player player, boolean active, boolean gMode, int index, ItemStack stack) {
        if (!active) {
            deactivate(player);
            return;
        }

        State state = state(player);
        state.active = true;
        state.pendingEmpty = stack.isEmpty();
        state.gMode = gMode;
        state.index = index;
        state.held = stack.isEmpty() ? ItemStack.EMPTY : stack.copy();
        state.lastSaved = ItemStack.EMPTY;
    }

    public static void setHeld(Player player, ItemStack stack) {
        State state = STATES.get(PlayerKey.of(player));
        if (state != null && state.active) {
            state.held = stack == null || stack.isEmpty() ? ItemStack.EMPTY : stack;
            state.pendingEmpty = state.held.isEmpty();
        }
    }

    /**
     * Records the rig stack that the virtual hand was synced from. The server controller
     * calls this whenever it refreshes {@link #held} straight from the chestplate, so the
     * next {@link #save} only writes back changes the virtual stack made itself.
     */
    public static void markSaved(Player player) {
        State state = STATES.get(PlayerKey.of(player));
        if (state != null && state.active) {
            state.lastSaved = state.held.copy();
        }
    }

    public static void setIndex(Player player, int index) {
        State state = STATES.get(PlayerKey.of(player));
        if (state != null) {
            state.index = index;
        }
    }

    public static void setGMode(Player player, boolean gMode) {
        State state = STATES.get(PlayerKey.of(player));
        if (state != null) {
            state.gMode = gMode;
        }
    }

    public static void deactivate(Player player) {
        State state = STATES.get(PlayerKey.of(player));
        if (state != null) {
            state.active = false;
            state.pendingEmpty = false;
            state.gMode = false;
            state.held = ItemStack.EMPTY;
            state.lastSaved = ItemStack.EMPTY;
        }
    }

    /**
     * Writes a changed held stack back to the chestplate. Returns true when the chestplate
     * contents changed, so the caller can broadcast the equipment slot.
     *
     * <p>The caller must have verified that the rig slot still holds the stack this state
     * was synced from; see {@link #isSlotUnchanged}. Writing back unconditionally would
     * overwrite a weapon another part of the inventory put into the slot in the meantime.</p>
     */
    public static boolean save(Player player) {
        State state = STATES.get(PlayerKey.of(player));
        if (state == null || !state.active || state.pendingEmpty) {
            return false;
        }

        if (state.held.isEmpty()) {
            if (!ChestRig.trySetWeapon(player, state.index, ItemStack.EMPTY)) {
                return false;
            }
            state.active = false;
            state.gMode = false;
            state.lastSaved = ItemStack.EMPTY;
            return true;
        }

        if (!ItemStack.matches(state.held, state.lastSaved)) {
            // A failed write (for example the new chestplate has fewer weapon slots) must not
            // update lastSaved, otherwise the change would be silently dropped.
            if (!ChestRig.trySetWeapon(player, state.index, state.held)) {
                return false;
            }
            state.lastSaved = state.held.copy();
            return true;
        }

        return false;
    }

    /**
     * Whether the rig slot still contains the stack this virtual hand was synced from.
     *
     * <p>While a rig weapon is held the inventory row stays live: the player can open the
     * inventory and put a different weapon into the same storage index. Writing the virtual
     * stack back after that would overwrite and destroy the new item, and duplicate the one
     * that was carried out. Callers therefore check identity before saving.</p>
     */
    public static boolean isSlotUnchanged(Player player, ItemStack stored) {
        State state = STATES.get(PlayerKey.of(player));
        if (state == null || !state.active) {
            return false;
        }
        if (state.pendingEmpty) {
            // After a throw the slot is expected to be empty until the trident comes back.
            return stored.isEmpty();
        }
        if (state.lastSaved.isEmpty()) {
            return stored.isEmpty();
        }
        return !stored.isEmpty() && ItemStack.matches(stored, state.lastSaved);
    }

    /**
     * Reloads the virtual stack from the rig. Used when the slot changed underneath the
     * virtual hand (an enchantment was normalized, or the player swapped the weapon).
     *
     * @return true when the virtual stack changed
     */
    public static boolean refreshFromRig(Player player, ItemStack stored) {
        State state = STATES.get(PlayerKey.of(player));
        if (state == null || !state.active) {
            return false;
        }
        ItemStack next = stored.isEmpty() ? ItemStack.EMPTY : stored.copy();
        if (ItemStack.matches(next, state.held)) {
            state.lastSaved = next;
            return false;
        }
        state.held = next;
        state.lastSaved = next.copy();
        state.pendingEmpty = next.isEmpty();
        if (state.pendingEmpty) {
            state.gMode = false;
        }
        return true;
    }

    public static void clear(Player player) {
        STATES.remove(PlayerKey.of(player));
    }

    private static State state(Player player) {
        return STATES.computeIfAbsent(PlayerKey.of(player), ignored -> new State());
    }

    private static final class State {
        private boolean active;
        private boolean pendingEmpty;
        private boolean gMode;
        private int index;
        private int hotbarSlot = -1;
        private ItemStack held = ItemStack.EMPTY;
        private ItemStack lastSaved = ItemStack.EMPTY;
    }
}