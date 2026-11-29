package org.goofert.waitforme;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;

import java.util.UUID;
import java.util.logging.Logger;

/**
 * Resolves WaitForMe permissions both in-game (via Bukkit/Paper) and during the
 * Configuration Phase by UUID (using optional LuckPerms integration when available,
 * with fallback to the default declared in plugin.yml).
 *
 * <p>All LuckPerms API imports are isolated in {@link LuckPermsBypassResolver} so
 * this class never triggers {@link NoClassDefFoundError} when LuckPerms is absent.
 */
public final class PermissionService {

    enum TristateResult {
        TRUE,
        FALSE,
        UNDEFINED
    }

    @FunctionalInterface
    interface AsyncPermissionBackend {
        TristateResult checkPermission(UUID uuid, String permission);
    }

    private final AsyncPermissionBackend luckPermsBackend;
    private final PermissionDefault bypassDefault;

    public PermissionService(Logger logger) {
        Permission perm = Bukkit.getPluginManager().getPermission(WaitManager.PERMISSION_BYPASS);
        this.bypassDefault = perm != null ? perm.getDefault() : PermissionDefault.FALSE;

        if (Bukkit.getPluginManager().isPluginEnabled("LuckPerms")) {
            this.luckPermsBackend = new LuckPermsBypassResolver(logger);
            logger.info("Hooked into LuckPerms for Configuration Phase bypass permission checks.");
        } else {
            this.luckPermsBackend = null;
        }
    }

    public boolean isLuckPermsHooked() {
        return luckPermsBackend != null;
    }

    /**
     * Checks {@code waitforme.bypass} for an online player in the Play phase.
     */
    public boolean hasBypass(Player player) {
        return player.hasPermission(WaitManager.PERMISSION_BYPASS);
    }

    /**
     * Resolves {@code waitforme.bypass} by UUID during the async Configuration Phase.
     * Must be called off the main server thread when LuckPerms is installed.
     */
    public boolean hasBypassAsync(UUID uuid) {
        if (uuid == null) {
            return false;
        }

        if (luckPermsBackend != null) {
            TristateResult result = luckPermsBackend.checkPermission(uuid, WaitManager.PERMISSION_BYPASS);
            if (result == TristateResult.TRUE) {
                return true;
            }
            if (result == TristateResult.FALSE) {
                return false;
            }
            // UNDEFINED falls through to the plugin.yml default below.
        }

        return evaluateDefaultBypass(uuid);
    }

    private boolean evaluateDefaultBypass(UUID uuid) {
        return switch (bypassDefault) {
            case TRUE -> true;
            case FALSE -> false;
            case OP -> Bukkit.getOfflinePlayer(uuid).isOp();
            case NOT_OP -> !Bukkit.getOfflinePlayer(uuid).isOp();
        };
    }
}
