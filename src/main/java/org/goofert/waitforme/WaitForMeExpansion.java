package org.goofert.waitforme;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Optional PlaceholderAPI expansion exposing WaitForMe state and counts.
 */
public final class WaitForMeExpansion extends PlaceholderExpansion {

    private final WaitForMe plugin;
    private final WaitManager waitManager;

    public WaitForMeExpansion(WaitForMe plugin, WaitManager waitManager) {
        this.plugin = plugin;
        this.waitManager = waitManager;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "waitforme";
    }

    @Override
    public @NotNull String getAuthor() {
        return String.join(", ", plugin.getPluginMeta().getAuthors());
    }

    @Override
    public @NotNull String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public @Nullable String onRequest(@Nullable OfflinePlayer player, @NotNull String params) {
        return switch (params.toLowerCase()) {
            case "current" -> String.valueOf(waitManager.getActivePlayerCount(null));
            case "required" -> String.valueOf(waitManager.getMinPlayers());
            case "state" -> waitManager.getState().name();
            case "players" -> waitManager.getWaitingPlayersText();
            default -> null;
        };
    }
}
