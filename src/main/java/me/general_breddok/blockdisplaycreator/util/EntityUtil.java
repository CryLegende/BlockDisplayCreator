package me.general_breddok.blockdisplaycreator.util;

import lombok.experimental.UtilityClass;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.jetbrains.annotations.NotNull;

import java.util.List;

@UtilityClass
public class EntityUtil {
    public void teleportEntityWithPassengers(@NotNull Entity entity, @NotNull Location location) {
        List<Entity> passengers = entity.getPassengers();

        entity.eject();
        entity.teleport(location);

        passengers.forEach(entity::addPassenger);
    }

    public void teleportEntityWithVehicle(@NotNull Entity entity, @NotNull Location location) {
        Entity vehicle = entity.getVehicle();
        if (vehicle == null) {
            return;
        }
        teleportEntityWithPassengers(vehicle, location);
    }

    public <E extends Entity> EntityType getEntityType(Class<E> entityClass) {
        for (EntityType type : EntityType.values()) {
            if (type.getEntityClass() != null && type.getEntityClass().isAssignableFrom(entityClass)) {
                return type;
            }
        }
        return null;
    }

    public boolean isSpawnable(@NotNull Class<? extends Entity> entityClass) {
        return getEntityType(entityClass) != null;
    }

    /**
     * The entity of an id in the loaded chunks around a place. No chunk is loaded for it.
     */
    public Entity getNearEntity(Location nearbyLoc, int entityId) {
        World world = nearbyLoc.getWorld();
        int centerX = nearbyLoc.getBlockX() >> 4;
        int centerZ = nearbyLoc.getBlockZ() >> 4;

        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (!world.isChunkLoaded(centerX + dx, centerZ + dz)) {
                    continue;
                }
                for (Entity entity : world.getChunkAt(centerX + dx, centerZ + dz).getEntities()) {
                    if (entity.getEntityId() == entityId) {
                        return entity;
                    }
                }
            }
        }
        return null;
    }
}
