package me.general_breddok.blockdisplaycreator.island;

import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * An island as the decoration limit needs it: who owns it, whether it is the spawn, and the chunks it spans (its whole
 * area, from its minimum to its maximum chunk, both included).
 */
final class IslandArea {

    final UUID id;
    final boolean spawn;
    @Nullable
    final OfflinePlayer owner;
    final int minChunkX;
    final int minChunkZ;
    final int maxChunkX;
    final int maxChunkZ;
    /**
     * The island itself, for {@link SuperiorIslands#inWorld}.
     */
    final Object handle;

    IslandArea(UUID id, boolean spawn, @Nullable OfflinePlayer owner, int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ, Object handle) {
        this.id = id;
        this.spawn = spawn;
        this.owner = owner;
        this.minChunkX = minChunkX;
        this.minChunkZ = minChunkZ;
        this.maxChunkX = maxChunkX;
        this.maxChunkZ = maxChunkZ;
        this.handle = handle;
    }

    boolean spans(int chunkX, int chunkZ) {
        return chunkX >= this.minChunkX && chunkX <= this.maxChunkX && chunkZ >= this.minChunkZ && chunkZ <= this.maxChunkZ;
    }
}
