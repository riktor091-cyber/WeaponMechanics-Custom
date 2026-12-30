package me.deecaad.weaponmechanics.weapon.projectile;

import com.cjcrafter.foliascheduler.GlobalSchedulerImplementation;
import com.cjcrafter.foliascheduler.TaskImplementation;
import me.deecaad.core.utils.LogLevel;
import me.deecaad.weaponmechanics.WeaponMechanics;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Spawns projectiles onto 1 central thread.
 */
public class SpigotProjectileSpawner extends ProjectileSpawner implements Runnable {

    private final List<AProjectile> projectiles;
    private @Nullable TaskImplementation<Void> task;

    /**
     * Initializes the spawner with the given plugin.
     *
     * @param plugin The non-null plugin used to register runnables
     */
    public SpigotProjectileSpawner(@NotNull Plugin plugin) {
        super(plugin);
        this.projectiles = new ArrayList<>();
    }

    @Override
    public void spawn(@NotNull AProjectile projectile) {
        if (!projectile.isOwnedByCurrentRegion()) {
            Bukkit.getScheduler().runTask(plugin, () -> spawn0(projectile));
            return;
        }

        spawn0(projectile);
    }

    private void spawn0(@NotNull AProjectile projectile) {
        if (!Bukkit.isPrimaryThread())
            throw new IllegalStateException("This method must be called on the primary thread");

        // Attach projectile managers, do first tick, and return if the projectile already died
        if (doFirstTick(projectile))
            return;

        projectiles.add(projectile);

        // If we haven't already started the "ticker," we should start it now
        if (task == null) {
            GlobalSchedulerImplementation scheduler = WeaponMechanics.getInstance().getFoliaScheduler().global();
            task = scheduler.runAtFixedRate(this, 1L, 1L);
        }
    }

    @Override
    public void run() {
        if (!Bukkit.getServer().isPrimaryThread())
            throw new IllegalStateException("This method must be called on the primary thread");

        // In-place compaction avoids LinkedList node churn while preserving tick order.
        int writeIndex = 0;
        for (int i = 0; i < projectiles.size(); i++) {
            AProjectile projectile = projectiles.get(i);
            if (projectile.isDead()) {
                projectile.remove();
                continue;
            }

            try {
                if (projectile.tick()) {
                    projectile.remove();
                    continue;
                }
            } catch (Throwable ex) {
                WeaponMechanics.getInstance().debugger.warning("An unhandled exception occurred while ticking a projectile", ex);
                projectile.remove();
                continue;
            }

            if (writeIndex != i) {
                projectiles.set(writeIndex, projectile);
            }
            writeIndex++;
        }

        if (writeIndex < projectiles.size()) {
            projectiles.subList(writeIndex, projectiles.size()).clear();
        }
    }
}
