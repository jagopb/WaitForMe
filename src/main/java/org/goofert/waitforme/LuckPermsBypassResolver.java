package org.goofert.waitforme;

import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.model.user.User;
import net.luckperms.api.util.Tristate;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/**
 * Isolated LuckPerms API helper loaded only when LuckPerms is enabled on the server.
 */
final class LuckPermsBypassResolver implements PermissionService.AsyncPermissionBackend {

    private static final long LOAD_TIMEOUT_SECONDS = 5L;

    private final Logger logger;

    LuckPermsBypassResolver(Logger logger) {
        this.logger = logger;
    }

    @Override
    public PermissionService.TristateResult checkPermission(UUID uuid, String permission) {
        try {
            LuckPerms luckPerms = LuckPermsProvider.get();
            User user = luckPerms.getUserManager()
                    .loadUser(uuid)
                    .get(LOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS);

            if (user == null) {
                return PermissionService.TristateResult.UNDEFINED;
            }

            Tristate tristate = user.getCachedData()
                    .getPermissionData()
                    .checkPermission(permission);

            return switch (tristate) {
                case TRUE -> PermissionService.TristateResult.TRUE;
                case FALSE -> PermissionService.TristateResult.FALSE;
                case UNDEFINED -> PermissionService.TristateResult.UNDEFINED;
            };
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            logger.warning("Interrupted while loading LuckPerms user " + uuid + " for bypass check.");
            return PermissionService.TristateResult.UNDEFINED;
        } catch (Exception ex) {
            logger.warning("Failed to query LuckPerms permission for " + uuid + ": " + ex.getMessage());
            return PermissionService.TristateResult.UNDEFINED;
        }
    }
}
