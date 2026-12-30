package me.deecaad.weaponmechanics.weapon.reload.ammo;

import me.deecaad.weaponmechanics.wrappers.PlayerWrapper;
import org.bukkit.inventory.ItemStack;

public interface IAmmoType {

    boolean hasAmmo(PlayerWrapper playerWrapper);

    default boolean hasAmmo(PlayerWrapper playerWrapper, boolean includeHeldSlot) {
        return hasAmmo(playerWrapper);
    }

    int removeAmmo(ItemStack weaponStack, PlayerWrapper playerWrapper, int amount, int maximumMagazineSize);

    default int removeAmmo(ItemStack weaponStack, PlayerWrapper playerWrapper, int amount, int maximumMagazineSize, boolean includeHeldSlot) {
        return removeAmmo(weaponStack, playerWrapper, amount, maximumMagazineSize);
    }

    void giveAmmo(ItemStack weaponStack, PlayerWrapper playerWrapper, int amount, int maximumMagazineSize);

    int getMaximumAmmo(PlayerWrapper playerWrapper, int maximumMagazineSize);

    default int getMaximumAmmo(PlayerWrapper playerWrapper, int maximumMagazineSize, boolean includeHeldSlot) {
        return getMaximumAmmo(playerWrapper, maximumMagazineSize);
    }
}