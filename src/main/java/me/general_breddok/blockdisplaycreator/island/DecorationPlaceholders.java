package me.general_breddok.blockdisplaycreator.island;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import me.general_breddok.blockdisplaycreator.render.ReducedEffects;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * PlaceholderAPI placeholders of BlockDisplayCreator ({@code %customblock_...%}). Loaded only when PlaceholderAPI is
 * there.
 * <ul>
 *     <li>{@code %customblock_ile_decorations%}: the decorations on the island of the player (online or not), as the
 *     island decoration limit counts them; 0 without an island.</li>
 *     <li>{@code %customblock_effects%}: {@code reduced} for a player who asked for fewer effects ({@code /bdc effects}),
 *     {@code full} for the others and for one who is not online.</li>
 * </ul>
 * The placeholders {@code %customblock_x%}, {@code %customblock_yaw%}... of the commands of a block are not these:
 * they are replaced by the plugin itself before PlaceholderAPI sees the text, and this expansion leaves them alone.
 */
public final class DecorationPlaceholders extends PlaceholderExpansion {

    private final IslandDecorations decorations;
    private final ReducedEffects effects;
    private final String version;

    public DecorationPlaceholders(IslandDecorations decorations, ReducedEffects effects, String version) {
        this.decorations = decorations;
        this.effects = effects;
        this.version = version;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "customblock";
    }

    @Override
    public @NotNull String getAuthor() {
        return "SkyHand";
    }

    @Override
    public @NotNull String getVersion() {
        return this.version;
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public boolean canRegister() {
        return true;
    }

    @Override
    public @Nullable String onRequest(OfflinePlayer player, @NotNull String params) {
        if ("ile_decorations".equalsIgnoreCase(params)) {
            return player == null ? "0" : String.valueOf(this.decorations.islandCountOf(player.getUniqueId()));
        }
        if ("effects".equalsIgnoreCase(params)) {
            return player != null && this.effects.isReduced(player.getUniqueId()) ? "reduced" : "full";
        }
        return null;
    }
}
