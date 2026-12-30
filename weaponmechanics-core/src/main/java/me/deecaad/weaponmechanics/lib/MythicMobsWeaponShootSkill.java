package me.deecaad.weaponmechanics.lib;

import io.lumine.mythic.api.adapters.AbstractEntity;
import io.lumine.mythic.api.adapters.AbstractLocation;
import io.lumine.mythic.api.config.MythicLineConfig;
import io.lumine.mythic.api.skills.*;
import io.lumine.mythic.bukkit.BukkitAdapter;
import me.deecaad.core.file.Configuration;
import me.deecaad.core.utils.RandomUtil;
import me.deecaad.core.utils.StringUtil;
import me.deecaad.weaponmechanics.WeaponMechanics;
import me.deecaad.weaponmechanics.WeaponMechanicsAPI;
import me.deecaad.weaponmechanics.weapon.projectile.weaponprojectile.Projectile;
import me.deecaad.weaponmechanics.weapon.reload.ammo.AmmoConfig;
import me.deecaad.weaponmechanics.weapon.shoot.ShootHandler;
import me.deecaad.weaponmechanics.wrappers.PlayerWrapper;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

public class MythicMobsWeaponShootSkill implements ITargetedEntitySkill, ITargetedLocationSkill {

    private final String weaponTitle;
    private final double spread;
    private final boolean targetHead;
    private final double forwardOffset;
    private final double rightOffset;
    private final double upOffset;
    private final boolean consumeAmmo;
    private final String noAmmoMessage;
    private final boolean debug;

    public MythicMobsWeaponShootSkill(MythicLineConfig config) {

        String weaponTitle = config.getString(new String[]{"weaponTitle", "weapon"});
        this.spread = Math.max(0, Math.toRadians(config.getDouble(new String[]{"spread"}, 0.0)));
        this.targetHead = config.getBoolean("head", true);

        this.forwardOffset = config.getDouble(new String[]{"forwardOffset", "forward", "f"}, 0.0);
        this.rightOffset = config.getDouble(new String[]{"rightOffset", "right", "r"}, 0.0);
        this.upOffset = config.getDouble(new String[]{"upOffset", "up", "u"}, 0.0);
        this.consumeAmmo = config.getBoolean("consumeAmmo", config.getBoolean("useAmmo", false));
        this.noAmmoMessage = config.getString("noAmmoMessage", "You don't have ammo!");
        this.debug = config.getBoolean("debug", false);

        // Parse an accurate weaponTitle (Checking case/spelling)
        try {
            weaponTitle = WeaponMechanics.getInstance().getWeaponHandler().getInfoHandler().getWeaponTitle(weaponTitle);
        } catch (IllegalArgumentException e) {
            // Error occurs if MythicMobs serializes before WeaponMechanics, so just skip fancy shit
        }

        this.weaponTitle = weaponTitle;
    }

    @Override
    public ThreadSafetyLevel getThreadSafetyLevel() {
        return ThreadSafetyLevel.SYNC_ONLY;
    }

    @Override
    public boolean getTargetsSpectators() {
        return false;
    }

    @Override
    public SkillResult castAtEntity(SkillMetadata skillMetadata, AbstractEntity abstractEntity) {
        Entity entity = abstractEntity.getBukkitEntity();

        Location target;
        if (targetHead && entity.getType().isAlive()) {
            target = ((LivingEntity) entity).getEyeLocation();
        } else {
            target = entity.getLocation();
            target.setY(target.getY() + entity.getHeight() / 2.0);
        }

        return castAtLocation(skillMetadata, BukkitAdapter.adapt(target));
    }

    @Override
    public SkillResult castAtLocation(SkillMetadata skillMetadata, AbstractLocation abstractLocation) {
        Entity entity = skillMetadata.getCaster().getEntity().getBukkitEntity();

        if (!(entity instanceof LivingEntity shooter))
            return SkillResult.ERROR;

        Location target = BukkitAdapter.adapt(abstractLocation);
        if (target.getWorld() != shooter.getWorld())
            return SkillResult.ERROR;

        // Preserve the original WM API path for unmodified skills.
        if (!consumeAmmo && forwardOffset == 0 && rightOffset == 0 && upOffset == 0) {
            applySpread(shooter.getLocation(), target);
            WeaponMechanicsAPI.shoot(shooter, weaponTitle, target);
            return SkillResult.SUCCESS;
        }

        WeaponMechanics wm = WeaponMechanics.getInstance();
        Configuration config = wm.getWeaponConfigurations();
        if (weaponTitle == null || !wm.getWeaponHandler().getInfoHandler().hasWeapon(weaponTitle)
            || config.getObject(weaponTitle + ".Projectile", Projectile.class) == null
            || config.getInt(weaponTitle + ".Shoot.Projectiles_Per_Shot") <= 0) {
            log("Missing weapon or projectile configuration");
            return SkillResult.ERROR;
        }

        ShootHandler handler = wm.getWeaponHandler().getShootHandler();
        Location origin = handler.getShootLocation(wm.getEntityWrapper(shooter), weaponTitle, true).clone();
        applyLocalOffset(shooter, origin);
        if (!Double.isFinite(origin.toVector().lengthSquared()) || origin.getWorld() != target.getWorld())
            return SkillResult.ERROR;
        applySpread(origin, target);
        Vector direction = target.toVector().subtract(origin.toVector());
        if (direction.lengthSquared() < 1.0E-6)
            direction = shooter.getEyeLocation().getDirection();
        if (!Double.isFinite(direction.lengthSquared()))
            return SkillResult.ERROR;

        if (consumeAmmo && !tryConsumeAmmo(skillMetadata, shooter, config))
            return SkillResult.ERROR;

        if (debug)
            log("Firing from " + origin + " toward " + target);
        handler.shoot(shooter, weaponTitle, origin, direction);
        return SkillResult.SUCCESS;
    }

    private void applySpread(Location origin, Location target) {
        if (spread != 0.0) {
            double delta = Math.tan(spread) * origin.distance(target);
            target.setX(target.getX() + RandomUtil.range(-delta, delta));
            target.setY(target.getY() + RandomUtil.range(-delta, delta));
            target.setZ(target.getZ() + RandomUtil.range(-delta, delta));
        }
    }

    private void applyLocalOffset(LivingEntity shooter, Location origin) {
        // Use the caster's local axes, including pitch. WM weapon offsets are already in origin.
        Vector forward = shooter.getEyeLocation().getDirection().normalize();
        Vector right = forward.getCrossProduct(new Vector(0, 1, 0));
        if (right.lengthSquared() < 1.0E-6)
            right = new Vector(1, 0, 0);
        else
            right.normalize();
        Vector up = right.getCrossProduct(forward).normalize();
        origin.add(right.multiply(rightOffset)).add(up.multiply(upOffset)).add(forward.multiply(forwardOffset));
    }

    private boolean tryConsumeAmmo(SkillMetadata data, LivingEntity shooter, Configuration config) {
        Player owner = findAmmoOwner(data, shooter);
        if (owner == null) {
            log("No player caster, trigger or passenger");
            return false;
        }

        AmmoConfig ammo = config.getObject(weaponTitle + ".Reload.Ammo", AmmoConfig.class);
        if (ammo == null || ammo.getAmmunitions().isEmpty()) {
            log("Missing Reload.Ammo configuration");
            return false;
        }

        int cost = config.getInt(weaponTitle + ".Shoot.Ammo_Per_Shot", 1);
        if (cost <= 0)
            return true;

        int size = config.getInt(weaponTitle + ".Reload.Magazine_Size", cost);
        PlayerWrapper wrapper = WeaponMechanics.getInstance().getPlayerWrapper(owner);
        // WM needs a weapon stack to select the ammo type. Leave the rider's held item alone.
        ItemStack weapon = WeaponMechanicsAPI.generateWeapon(weaponTitle);
        if (weapon == null)
            return false;
        if (debug)
            log("Ammo owner=" + owner.getName() + ", cost=" + cost);

        if (ammo.hasAmmo(weaponTitle, weapon, wrapper) && ammo.getMaximumAmmo(weapon, wrapper, size) >= cost) {
            int removed = ammo.removeAmmo(weapon, wrapper, cost, size);
            if (removed >= cost)
                return true;
            if (removed > 0)
                ammo.giveAmmo(weapon, wrapper, removed, size);
        }

        if (!noAmmoMessage.isEmpty())
            owner.sendMessage(StringUtil.colorBukkit(noAmmoMessage));
        log("Insufficient ammunition");
        return false;
    }

    private @Nullable Player findAmmoOwner(SkillMetadata data, LivingEntity shooter) {
        if (shooter instanceof Player player)
            return player;
        AbstractEntity trigger = data.getTrigger();
        if (trigger != null && trigger.getBukkitEntity() instanceof Player player)
            return player;
        return findPlayerPassenger(shooter);
    }

    private @Nullable Player findPlayerPassenger(Entity entity) {
        for (Entity passenger : entity.getPassengers()) {
            if (passenger instanceof Player player)
                return player;
            Player nested = findPlayerPassenger(passenger);
            if (nested != null)
                return nested;
        }
        return null;
    }

    private void log(String message) {
        if (debug)
            WeaponMechanics.getInstance().debugger.info("[MythicMobsShoot] " + weaponTitle + " | " + message);
    }
}
