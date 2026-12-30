package me.deecaad.weaponmechanics.lib;

import io.lumine.mythic.api.adapters.AbstractEntity;
import io.lumine.mythic.api.adapters.AbstractLocation;
import io.lumine.mythic.api.config.MythicLineConfig;
import io.lumine.mythic.api.skills.ITargetedEntitySkill;
import io.lumine.mythic.api.skills.ITargetedLocationSkill;
import io.lumine.mythic.api.skills.SkillMetadata;
import io.lumine.mythic.api.skills.SkillResult;
import io.lumine.mythic.api.skills.ThreadSafetyLevel;
import io.lumine.mythic.bukkit.BukkitAdapter;
import me.deecaad.core.file.Configuration;
import me.deecaad.core.mechanics.CastData;
import me.deecaad.core.mechanics.MechanicManager;
import me.deecaad.core.utils.StringUtil;
import me.deecaad.weaponmechanics.WeaponMechanics;
import me.deecaad.weaponmechanics.WeaponMechanicsAPI;
import me.deecaad.weaponmechanics.utils.CustomTag;
import me.deecaad.weaponmechanics.weapon.projectile.weaponprojectile.Projectile;
import me.deecaad.weaponmechanics.weapon.reload.ammo.AmmoConfig;
import me.deecaad.weaponmechanics.weapon.shoot.ShootHandler;
import me.deecaad.weaponmechanics.wrappers.PlayerWrapper;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class MythicMobsWeaponShootSkill implements ITargetedEntitySkill, ITargetedLocationSkill {

    private static final int MAX_COOLDOWN_ENTRIES = 256;

    private final String weaponTitle;
    private final double spread;
    private final boolean targetHead;
    private final double forwardOffset;
    private final double rightOffset;
    private final double upOffset;
    private final boolean consumeAmmo;
    private final boolean includeHeldSlot;
    private final String formattedNoAmmoMessage;
    private final @Nullable Component noAmmoActionBarComponent;
    private final boolean noAmmoActionBar;
    private final long noAmmoCooldownMillis;
    private final String ammoOwnerMode;
    private final int ammoCostOverride;
    private final boolean useWeaponOffsets;
    private final String fireFrom;
    private final double speedMultiplier;
    private final boolean triggerOutOfAmmo;
    private final boolean debug;

    private final Map<UUID, Long> lastNoAmmoNotice = new ConcurrentHashMap<>();
    private volatile @Nullable ItemStack cachedDummyWeapon;

    public MythicMobsWeaponShootSkill(MythicLineConfig config) {

        String weaponTitle = config.getString(new String[]{"weaponTitle", "weapon"});
        this.spread = Math.max(0, Math.toRadians(config.getDouble(new String[]{"spread"}, 0.0)));
        this.targetHead = config.getBoolean("head", true);

        this.forwardOffset = config.getDouble(new String[]{"forwardOffset", "forward", "f"}, 0.0);
        this.rightOffset = config.getDouble(new String[]{"rightOffset", "right", "r"}, 0.0);
        this.upOffset = config.getDouble(new String[]{"upOffset", "up", "u"}, 0.0);
        this.consumeAmmo = config.getBoolean("consumeAmmo", config.getBoolean("useAmmo", false));
        this.includeHeldSlot = config.getBoolean("includeHeldSlot", false);

        String rawNoAmmoMessage = config.getString("noAmmoMessage", "You don't have ammo!");
        this.formattedNoAmmoMessage = (rawNoAmmoMessage == null || rawNoAmmoMessage.isEmpty())
            ? ""
            : StringUtil.colorBukkit(rawNoAmmoMessage);
        this.noAmmoActionBar = config.getBoolean("noAmmoActionBar", false);
        this.noAmmoActionBarComponent = (this.noAmmoActionBar && !this.formattedNoAmmoMessage.isEmpty())
            ? LegacyComponentSerializer.legacySection().deserialize(this.formattedNoAmmoMessage)
            : null;
        this.noAmmoCooldownMillis = Math.max(0L, config.getLong(new String[]{"noAmmoCooldown", "noAmmoCooldownMs"}, 1000L));

        String rawOwnerMode = config.getString("ammoOwner", "auto");
        this.ammoOwnerMode = rawOwnerMode == null ? "auto" : rawOwnerMode.toLowerCase(Locale.ROOT);
        this.ammoCostOverride = config.getInteger(new String[]{"ammoCost", "ammoPerShot"}, -1);
        this.useWeaponOffsets = config.getBoolean("useWeaponOffsets", true);

        String rawFireFrom = config.getString("fireFrom", "shootLocation");
        this.fireFrom = rawFireFrom == null ? "shootlocation" : rawFireFrom.toLowerCase(Locale.ROOT);

        double rawSpeed = config.getDouble(new String[]{"speedMultiplier", "speed"}, 1.0);
        this.speedMultiplier = (Double.isFinite(rawSpeed) && rawSpeed > 0.0) ? rawSpeed : 1.0;
        this.triggerOutOfAmmo = config.getBoolean("triggerOutOfAmmo", false);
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
        if (abstractEntity == null)
            return SkillResult.ERROR;

        Entity entity = abstractEntity.getBukkitEntity();
        if (entity == null)
            return SkillResult.ERROR;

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
        if (skillMetadata == null || skillMetadata.getCaster() == null || skillMetadata.getCaster().getEntity() == null || abstractLocation == null)
            return SkillResult.ERROR;

        Entity entity = skillMetadata.getCaster().getEntity().getBukkitEntity();
        if (!(entity instanceof LivingEntity shooter))
            return SkillResult.ERROR;

        Location target = BukkitAdapter.adapt(abstractLocation);
        if (target.getWorld() == null || target.getWorld() != shooter.getWorld())
            return SkillResult.ERROR;

        boolean usesDefaultPath = !consumeAmmo
            && spread == 0.0
            && forwardOffset == 0.0
            && rightOffset == 0.0
            && upOffset == 0.0
            && speedMultiplier == 1.0
            && useWeaponOffsets
            && "shootlocation".equals(fireFrom);

        // Preserve the original WM API path when no custom options are active.
        if (usesDefaultPath) {
            if (weaponTitle == null || !WeaponMechanics.getInstance().getWeaponHandler().getInfoHandler().hasWeapon(weaponTitle)) {
                log("Missing weapon configuration");
                return SkillResult.ERROR;
            }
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
        Location origin = resolveOrigin(wm, handler, shooter);
        applyLocalOffset(shooter, origin);
        if (!Double.isFinite(origin.toVector().lengthSquared()) || origin.getWorld() == null || origin.getWorld() != target.getWorld())
            return SkillResult.ERROR;

        Vector direction = target.toVector().subtract(origin.toVector());
        if (direction.lengthSquared() < 1.0E-6)
            direction = shooter.getEyeLocation().getDirection();
        if (!Double.isFinite(direction.lengthSquared()))
            return SkillResult.ERROR;

        if (consumeAmmo && !tryConsumeAmmo(skillMetadata, shooter, config))
            return SkillResult.ERROR;

        log("Firing from " + origin + " toward " + target + " (spread=" + spread + ", speedMult=" + speedMultiplier + ")");
        handler.shoot(shooter, weaponTitle, origin, direction, spread, speedMultiplier);
        return SkillResult.SUCCESS;
    }

    private Location resolveOrigin(WeaponMechanics wm, ShootHandler handler, LivingEntity shooter) {
        if ("feet".equals(fireFrom)) {
            return shooter.getLocation().clone();
        }
        if ("eye".equals(fireFrom) || !useWeaponOffsets) {
            return shooter.getEyeLocation().clone();
        }
        return handler.getShootLocation(wm.getEntityWrapper(shooter), weaponTitle, true).clone();
    }

    private void applyLocalOffset(LivingEntity shooter, Location origin) {
        if (forwardOffset == 0.0 && rightOffset == 0.0 && upOffset == 0.0)
            return;

        // Use the caster's local axes, including pitch. Fall back to yaw when looking straight up/down.
        Vector forward = shooter.getEyeLocation().getDirection();
        if (forward.lengthSquared() < 1.0E-6) {
            forward = new Vector(0, 0, 1);
        } else {
            forward.normalize();
        }

        Vector right = forward.getCrossProduct(new Vector(0, 1, 0));
        if (right.lengthSquared() < 1.0E-6) {
            double yawRad = Math.toRadians(shooter.getLocation().getYaw());
            right = new Vector(-Math.cos(yawRad), 0, -Math.sin(yawRad));
        } else {
            right.normalize();
        }

        Vector up = right.getCrossProduct(forward).normalize();
        origin.add(right.multiply(rightOffset)).add(up.multiply(upOffset)).add(forward.multiply(forwardOffset));
    }

    private boolean tryConsumeAmmo(SkillMetadata data, LivingEntity shooter, Configuration config) {
        Player owner = findAmmoOwner(data, shooter);
        if (owner == null) {
            log("No eligible player owner found for ammoOwner=" + ammoOwnerMode);
            return false;
        }

        if (!Bukkit.isOwnedByCurrentRegion(owner)) {
            log("Ammo owner " + owner.getName() + " is not owned by the current region thread (Folia safety)");
            return false;
        }

        AmmoConfig ammo = config.getObject(weaponTitle + ".Reload.Ammo", AmmoConfig.class);
        if (ammo == null || ammo.getAmmunitions().isEmpty()) {
            log("Missing Reload.Ammo configuration");
            return false;
        }

        int cost = ammoCostOverride >= 0 ? ammoCostOverride : config.getInt(weaponTitle + ".Shoot.Ammo_Per_Shot", 1);
        if (cost <= 0)
            return true;

        int size = config.getInt(weaponTitle + ".Reload.Magazine_Size", cost);
        PlayerWrapper wrapper = WeaponMechanics.getInstance().getPlayerWrapper(owner);
        ItemStack weapon = getDummyWeaponStack(ammo.getAmmunitions().size() > 1);
        log("Ammo owner=" + owner.getName() + ", cost=" + cost + ", includeHeldSlot=" + includeHeldSlot);

        if (ammo.hasAmmo(weaponTitle, weapon, wrapper, includeHeldSlot, false)
            && ammo.getMaximumAmmo(weapon, wrapper, size, includeHeldSlot) >= cost) {
            int removed = ammo.removeAmmo(weapon, wrapper, cost, size, includeHeldSlot);
            if (removed >= cost)
                return true;
            if (removed > 0)
                ammo.giveAmmo(weapon, wrapper, removed, size);
        }

        if (triggerOutOfAmmo) {
            MechanicManager outOfAmmoMechanics = ammo.getOutOfAmmoMechanics();
            if (outOfAmmoMechanics != null) {
                outOfAmmoMechanics.use(new CastData(owner, weaponTitle, weapon));
            }
        }

        sendNoAmmoFeedback(owner);
        log("Insufficient ammunition");
        return false;
    }

    private ItemStack getDummyWeaponStack(boolean cloneRequired) {
        ItemStack template = cachedDummyWeapon;
        if (template == null) {
            // Lightweight marker stack avoids full ItemMeta/lore/placeholder generation on every shot.
            template = new ItemStack(Material.STICK);
            CustomTag.WEAPON_TITLE.setString(template, weaponTitle);
            CustomTag.AMMO_TYPE_INDEX.setInteger(template, 0);
            cachedDummyWeapon = template;
        }
        return cloneRequired ? template.clone() : template;
    }

    private void sendNoAmmoFeedback(Player owner) {
        if (formattedNoAmmoMessage.isEmpty())
            return;

        if (noAmmoCooldownMillis > 0L) {
            long now = System.currentTimeMillis();
            if (lastNoAmmoNotice.size() > MAX_COOLDOWN_ENTRIES) {
                long cutoff = now - noAmmoCooldownMillis;
                lastNoAmmoNotice.entrySet().removeIf(entry -> entry.getValue() < cutoff);
            }
            Long previous = lastNoAmmoNotice.get(owner.getUniqueId());
            if (previous != null && (now - previous) < noAmmoCooldownMillis)
                return;
            lastNoAmmoNotice.put(owner.getUniqueId(), now);
        }

        if (noAmmoActionBar && noAmmoActionBarComponent != null) {
            owner.sendActionBar(noAmmoActionBarComponent);
        } else {
            owner.sendMessage(formattedNoAmmoMessage);
        }
    }

    private @Nullable Player findAmmoOwner(SkillMetadata data, LivingEntity shooter) {
        return switch (ammoOwnerMode) {
            case "caster" -> shooter instanceof Player player ? player : null;
            case "trigger" -> {
                AbstractEntity trigger = data.getTrigger();
                yield (trigger != null && trigger.getBukkitEntity() instanceof Player player) ? player : null;
            }
            case "passenger" -> findPlayerPassenger(shooter);
            default -> {
                if (shooter instanceof Player player)
                    yield player;
                AbstractEntity trigger = data.getTrigger();
                if (trigger != null && trigger.getBukkitEntity() instanceof Player player)
                    yield player;
                yield findPlayerPassenger(shooter);
            }
        };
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
