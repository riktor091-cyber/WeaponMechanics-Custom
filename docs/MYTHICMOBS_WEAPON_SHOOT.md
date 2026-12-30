# MythicMobs `weaponMechanicsShoot` Documentation (`v4.3.1-riktor.2`)

Complete reference for the enhanced `weaponMechanicsShoot` MythicMobs skill and related runtime fixes included in **WeaponMechanics Custom `v4.3.1-riktor.2`**.

> All parameters are optional and backward-compatible with stock WeaponMechanics skills and `WM-4.3.1-Riktor.patch`.

---

## Quick Syntax

```yaml
- weaponMechanicsShoot{weapon=ak47;consumeAmmo=true;ammoOwner=auto;includeHeldSlot=true;noAmmoMessage="<red>Mermi bitti!";noAmmoActionBar=true;noAmmoCooldown=1000;spread=0.5;head=true;useWeaponOffsets=false;fireFrom=eye;forward=5.0;up=1.2;right=0.0;speedMultiplier=1.0;triggerOutOfAmmo=false;debug=false} @Forward{f=150} ~onInteract
```

---

## Full Parameter Reference

| Parameter | Aliases | Type | Default | Description |
| --- | --- | --- | --- | --- |
| `weaponTitle` | `weapon` | String | — | WeaponMechanics weapon ID (case-corrected at load time if WM is already loaded). |
| `spread` | — | Double | `0.0` | Spread angle in **degrees**. Applied **independently per projectile** inside `ShootHandler` (fixes multi-pellet weapons firing along a single line). |
| `head` | — | Boolean | `true` | When targeting an entity (`@target`), aims at eye location if `true` or center mass (`height / 2`) if `false`. |
| `forwardOffset` | `forward`, `f` | Double | `0.0` | Local forward offset along the caster's eye direction (includes pitch). |
| `rightOffset` | `right`, `r` | Double | `0.0` | Local right offset (uses yaw-based fallback when pitch is near `±90°`). |
| `upOffset` | `up`, `u` | Double | `0.0` | Local up offset relative to the caster's eye direction. |
| `consumeAmmo` | `useAmmo` | Boolean | `false` | Enables ammo checking & consumption via the weapon's `Reload.Ammo` config. |
| `includeHeldSlot` | — | Boolean | `false` | When `true`, allows ammo in the owner's active hotbar slot to be consumed (recommended for vehicle/turret riders). |
| `ammoOwner` | — | String | `auto` | Which player pays ammo: `auto` (`caster → trigger → passenger`), `caster`, `trigger`, or `passenger` (recursive nested passenger search). |
| `ammoCost` | `ammoPerShot` | Int | `-1` | Overrides `Shoot.Ammo_Per_Shot` when `>= 0`. Set to `0` to require a valid ammo owner/config without removing ammo. |
| `noAmmoMessage` | — | String | `"You don't have ammo!"` | Message shown when ammo is insufficient. Empty string `""` disables feedback. Supports **both MiniMessage** (e.g. `<red>`, `<#ff5555>`, `<gradient:...>`) **and legacy `&` codes** (e.g. `&c`). |
| `noAmmoActionBar` | — | Boolean | `false` | Sends `noAmmoMessage` to the player's **ActionBar** instead of chat. |
| `noAmmoCooldown` | `noAmmoCooldownMs` | Long | `1000` | Per-player cooldown (ms) between out-of-ammo notifications to prevent spam on rapid/auto skills. Set `0` to disable. |
| `triggerOutOfAmmo` | — | Boolean | `false` | Runs `Reload.Ammo.Out_Of_Ammo_Mechanics` on the ammo owner when ammo is insufficient. |
| `useWeaponOffsets` | — | Boolean | `true` | Uses WM's configured `Shoot.Offsets` when `fireFrom=shootLocation`. Set `false` for turrets/vehicles so handheld weapon offsets do not skew the muzzle. |
| `fireFrom` | — | String | `shootLocation` | Base origin before local offsets: `shootLocation`, `eye`, or `feet`. |
| `speedMultiplier` | `speed` | Double | `1.0` | Multiplies `Shoot.Projectile_Speed`. Invalid (`<= 0`, `NaN`, `Infinity`) values fall back to `1.0`. |
| `debug` | — | Boolean | `false` | Logs origin, target, spread, speed multiplier, ammo owner, cost, and error reasons to console. |

---

## Important Notes & Differences vs Earlier Build

1. **MiniMessage + legacy color support in `noAmmoMessage` (added in `v4.3.1-riktor.2`):**
   `noAmmoMessage` is pre-parsed once via `MiniMessage.miniMessage().deserialize(StringUtil.colorAdventure(...))` and sent as an Adventure `Component` to both chat and ActionBar. Both MiniMessage tags (`<red>Mermi bitti!`) and legacy `&` color codes (`&cMermi bitti!`) work seamlessly.
2. **Legacy fast path:**
   When `consumeAmmo=false`, `spread=0.0`, `forward=0`, `right=0`, `up=0`, `speedMultiplier=1.0`, `useWeaponOffsets=true`, and `fireFrom=shootLocation`, the skill delegates directly to `WeaponMechanicsAPI.shoot(shooter, weaponTitle, target)`.
3. **Per-projectile spread (`ShootHandler`):**
   Multi-pellet weapons (`Projectiles_Per_Shot > 1`) now randomize each pellet's vector independently inside `ShootHandler.shootInternal(...)` rather than sharing one pre-spread vector.
4. **Dummy marker `ItemStack`:**
   When `consumeAmmo=true`, the skill no longer calls `WeaponMechanicsAPI.generateWeapon(...)` on every shot. It caches a lightweight `STICK` marker stack containing only `WEAPON_TITLE` and `AMMO_TYPE_INDEX=0` (cloned only when a weapon has multiple ammo types), and suppresses spurious `Ammo_Switch_Mechanics` triggers.
5. **Folia safety:**
   Before accessing an ammo owner's inventory, the skill verifies `Bukkit.isOwnedByCurrentRegion(owner)`. If the ammo owner is on a different region thread, it safely aborts (logs when `debug=true`) instead of causing cross-region inventory errors.
6. **Notification cooldown default:**
   `noAmmoCooldown` now defaults to `1000` ms (was unthrottled in the original patch). Set `noAmmoCooldown=0` if you want a message on every failed shot.
7. **Vehicle / turret origin tip:**
   With `useWeaponOffsets=true` (default), the weapon's own handheld `Shoot.Offsets` are applied *before* `forward`/`right`/`up`. For mounted vehicles such as `ah1z`, set `useWeaponOffsets=false;fireFrom=eye` so the muzzle starts cleanly from the entity's eye position.

---

## Related Core Fixes Included in `v4.3.1-riktor.1`+

- **`ItemAmmo.giveOrDrop`:**
  - Fixed oversized stack bug (`clone.setAmount(maximumStackSize)` instead of `amount`, clamped to `Math.max(1, Math.min(item.maxStackSize, inv.maxStackSize))`).
  - Now uses `inventory.addItem(...)` and drops only returned leftovers instead of dropping whenever `firstEmpty() == -1` (so partial existing ammo stacks fill properly on refund).
- **`IAmmoType` / `AmmoConfig` / `ItemAmmo`:**
  - Added backward-compatible `includeHeldSlot` and `triggerSwitchMechanics` overloads and an empty `ammunitions` guard.
- **`TriggerEntityListeners`:**
  - Added `EntityRemoveFromWorldEvent` handler (excluding players) to clean up non-player `EntityWrapper` instances on despawn, chunk unload, and plugin removal.
- **`WeaponMechanics`:**
  - Switched `entityWrappers` to `ConcurrentHashMap` with `computeIfAbsent` for Folia thread safety.
- **`SpigotProjectileSpawner`:**
  - Replaced `LinkedList` with `ArrayList` + in-place compaction (lower GC churn, better cache locality, same tick order).
- **`ShootLocationChooser`:**
  - Cached `Vivecraft_Spigot_Extensions` lookup via `refreshVivecraftHook()` instead of calling `PluginManager.getPlugin(...)` on every shot.

---

## Java API Additions (`ShootHandler`)

```java
// Non-mutating explicit origin shoot
shootHandler.shoot(LivingEntity entity, String weaponTitle, Location origin, Vector direction);

// Non-mutating explicit origin shoot with per-projectile spread (radians) and speed multiplier
shootHandler.shoot(LivingEntity entity, String weaponTitle, Location origin, Vector direction, double spreadRadians, double speedMultiplier);
```

See [examples/mythicmobs-examples.yml](examples/mythicmobs-examples.yml) for ready-to-use MythicMobs configurations.
