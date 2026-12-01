package com.wlsnb.arrowslot.network;

import com.wlsnb.arrowslot.ArrowSlotMod;
import com.wlsnb.arrowslot.registry.ModDataComponents;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.UUID;

/**
 * Selects the ammo slot a weapon uses.
 *
 * <p>The weapon is identified by its {@code weapon_id} component instead of "whatever is in
 * the main hand". Re-resolving the weapon on the server would apply the choice to the wrong
 * stack whenever the player swapped items within the same tick, and a bow in the offhand
 * would always be mistaken for the main-hand bow.</p>
 *
 * @param weaponId  the weapon's id, or {@code null} to let the server resolve the held weapon
 * @param candidate the candidate index, or a negative value to reset to the default slot
 */
public record SelectAmmoPayload(UUID weaponId, int candidate) implements CustomPacketPayload {
    /** Marker id for "the client could not resolve a weapon id". */
    private static final UUID NO_WEAPON = new UUID(0L, 0L);

    public static final CustomPacketPayload.Type<SelectAmmoPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(ArrowSlotMod.MOD_ID, "select_ammo"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SelectAmmoPayload> STREAM_CODEC =
            StreamCodec.composite(
                    UUIDUtil.STREAM_CODEC,
                    payload -> payload.weaponId() == null ? NO_WEAPON : payload.weaponId(),
                    ByteBufCodecs.VAR_INT,
                    SelectAmmoPayload::candidate,
                    SelectAmmoPayload::new
            );

    /** Builds a payload for the given weapon, using the server-side fallback when it has no id yet. */
    public static SelectAmmoPayload of(ItemStack weapon, int candidate) {
        UUID id = weapon.isEmpty() ? null : weapon.get(ModDataComponents.WEAPON_ID.get());
        return new SelectAmmoPayload(id == null ? NO_WEAPON : id, candidate);
    }

    /** The weapon id carried by this payload, or {@code null} when the client had none. */
    public UUID resolvedWeaponId() {
        return NO_WEAPON.equals(this.weaponId) ? null : this.weaponId;
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
