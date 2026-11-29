package org.goofert.waitforme;

import io.papermc.paper.connection.PlayerConfigurationConnection;
import io.papermc.paper.connection.PlayerConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Handles building, displaying, refreshing, and closing Paper native waiting dialogs
 * for both configuration-phase connections and in-game players across Paper 1.21.7 – 26.3+.
 */
public final class DialogService {

    private static final String VERTICAL_PADDING = "\n\n\n\n";
    private static final String DEFAULT_LOCKED_TITLE = "<red><bold>Server Locked</bold></red>";
    private static final String DEFAULT_LOCKED_BODY =
            "<white>The server has been manually locked by an administrator.</white>\n"
                    + "<gray>Please wait until it is unlocked.</gray>";

    // Compatibility lookups for methods introduced after Paper 1.21.7.
    private static final Method CLOSE_DIALOG_METHOD = findMethod(Audience.class, "closeDialog");
    private static final Method IS_CONNECTED_METHOD = findMethod(PlayerConnection.class, "isConnected");

    private final Set<UUID> activePlayerDialogs = new HashSet<>();

    private static Method findMethod(Class<?> type, String name) {
        try {
            return type.getMethod(name);
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    /**
     * Checks whether a {@link PlayerConfigurationConnection} is still connected,
     * using {@code PlayerConnection#isConnected()} when available (Paper 1.21.8+ / 26.3+)
     * and falling back to {@code true} on Paper 1.21.7 where disconnect events handle cleanup.
     */
    public static boolean isConnectionActive(PlayerConfigurationConnection connection) {
        if (connection == null) {
            return false;
        }
        if (IS_CONNECTED_METHOD == null) {
            return true;
        }
        try {
            return Boolean.TRUE.equals(IS_CONNECTED_METHOD.invoke(connection));
        } catch (ReflectiveOperationException ignored) {
            return true;
        }
    }

    /**
     * Invokes {@code Audience#closeDialog()} when supported by the running Paper version.
     */
    private static void closeDialogCompat(Audience audience) {
        if (CLOSE_DIALOG_METHOD == null || audience == null) {
            return;
        }
        try {
            CLOSE_DIALOG_METHOD.invoke(audience);
        } catch (ReflectiveOperationException ignored) {
            // Best-effort close; finishing configuration or disconnecting closes the dialog cleanly.
        }
    }

    /**
     * Builds the appropriate waiting dialog based on {@link WaitManager#getOverrideMode()}:
     * displays the manual-lock dialog when {@link WaitManager.OverrideMode#FORCE_LOCKED}
     * is active, or the standard waiting-for-players dialog otherwise.
     */
    public Dialog createWaitingDialog(
            WaitManager waitManager,
            int current,
            String waitingPlayers,
            Runnable onDisconnect
    ) {
        boolean manuallyLocked = waitManager.getOverrideMode() == WaitManager.OverrideMode.FORCE_LOCKED;

        Component title = manuallyLocked
                ? waitManager.formatMessageWithFallback("messages.dialog.locked-title", DEFAULT_LOCKED_TITLE, current, 0, waitingPlayers)
                : waitManager.formatMessage("messages.dialog.title", current, 0, waitingPlayers);
        Component body = manuallyLocked
                ? waitManager.formatMessageWithFallback("messages.dialog.locked-body", DEFAULT_LOCKED_BODY, current, 0, waitingPlayers)
                : waitManager.formatMessage("messages.dialog.body", current, 0, waitingPlayers);
        Component disconnectLabel = waitManager.formatMessage("messages.dialog.disconnect-button", current, 0, waitingPlayers);

        return createWaitingDialog(title, body, disconnectLabel, onDisconnect);
    }

    /**
     * Builds a centered single-column multi-action dialog displaying the waiting
     * message with vertical padding and a Disconnect button backed by a direct
     * {@link DialogAction#customClick} callback (with no hover tooltip).
     */
    public Dialog createWaitingDialog(
            Component title,
            Component body,
            Component disconnectLabel,
            Runnable onDisconnect
    ) {
        ActionButton disconnectButton = ActionButton.builder(disconnectLabel)
                .action(DialogAction.customClick(
                        (view, audience) -> onDisconnect.run(),
                        ClickCallback.Options.builder()
                                .uses(1)
                                .build()
                ))
                .build();

        Component paddedBody = Component.text(VERTICAL_PADDING).append(body);

        DialogBase base = DialogBase.builder(title)
                .canCloseWithEscape(false)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.CLOSE)
                .body(List.of(DialogBody.plainMessage(paddedBody)))
                .build();

        return Dialog.create(factory -> factory.empty()
                .base(base)
                .type(DialogType.multiAction(List.of(disconnectButton))
                        .columns(1)
                        .build()));
    }

    /**
     * Shows or refreshes the waiting dialog for a connection in the configuration phase.
     */
    public void showWaitingDialog(PlayerConfigurationConnection connection, Dialog dialog) {
        if (isConnectionActive(connection)) {
            connection.getAudience().showDialog(dialog);
        }
    }

    /**
     * Closes any open dialog for a connection in the configuration phase.
     */
    public void closeWaitingDialog(PlayerConfigurationConnection connection) {
        if (isConnectionActive(connection)) {
            closeDialogCompat(connection.getAudience());
        }
    }

    /**
     * Shows or refreshes the waiting dialog for an online player (fallback if in-game while locked).
     */
    public void showWaitingDialog(Player player, Dialog dialog) {
        if (!player.isOnline()) {
            return;
        }
        player.showDialog(dialog);
        activePlayerDialogs.add(player.getUniqueId());
    }

    /**
     * Refreshes the waiting dialog for any locked in-game players and closes dialogs
     * for any tracked players no longer in that map.
     */
    public void syncPlayerDialogs(Map<Player, Dialog> lockedPlayerDialogs) {
        Set<UUID> lockedIds = new HashSet<>(lockedPlayerDialogs.size());
        for (Map.Entry<Player, Dialog> entry : lockedPlayerDialogs.entrySet()) {
            Player player = entry.getKey();
            if (player.isOnline()) {
                lockedIds.add(player.getUniqueId());
                showWaitingDialog(player, entry.getValue());
            }
        }

        Set<UUID> toClose = new HashSet<>(activePlayerDialogs);
        toClose.removeAll(lockedIds);
        for (UUID uuid : toClose) {
            activePlayerDialogs.remove(uuid);
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.isOnline()) {
                closeDialogCompat(player);
            }
        }
    }

    /**
     * Closes the waiting dialog for all tracked in-game players.
     */
    public void closeAllPlayerDialogs() {
        for (UUID uuid : Set.copyOf(activePlayerDialogs)) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.isOnline()) {
                closeDialogCompat(player);
            }
        }
        activePlayerDialogs.clear();
    }

    /**
     * Removes a disconnected player from internal in-game dialog tracking.
     */
    public void untrackPlayer(UUID playerId) {
        activePlayerDialogs.remove(playerId);
    }
}
