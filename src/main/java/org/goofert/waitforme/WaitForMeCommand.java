package org.goofert.waitforme;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Handles the /waitforme command (status, reload, and modes <auto|lock|unlock>)
 * with permission-aware tab completion.
 */
public final class WaitForMeCommand implements TabExecutor {

    private static final String DEFAULT_MODES_USAGE =
            "<yellow>Usage:</yellow> <white>/waitforme modes \\<auto|lock|unlock></white>";

    private final WaitManager waitManager;

    public WaitForMeCommand(WaitManager waitManager) {
        this.waitManager = waitManager;
    }

    @Override
    public boolean onCommand(
            @NotNull CommandSender sender,
            @NotNull Command command,
            @NotNull String label,
            @NotNull String @NotNull [] args
    ) {
        if (args.length == 0) {
            sender.sendMessage(waitManager.formatCommandMessage("messages.commands.usage"));
            return true;
        }

        String subcommand = args[0].toLowerCase(Locale.ROOT);
        switch (subcommand) {
            case "status" -> handleStatus(sender);
            case "reload" -> handleReload(sender);
            case "modes" -> handleModes(sender, args);
            default -> sender.sendMessage(waitManager.formatCommandMessage("messages.commands.usage"));
        }
        return true;
    }

    private void handleStatus(CommandSender sender) {
        sender.sendMessage(waitManager.formatStatusMessage());
    }

    private void handleReload(CommandSender sender) {
        if (!sender.hasPermission(WaitManager.PERMISSION_ADMIN)) {
            sender.sendMessage(waitManager.formatCommandMessage("messages.commands.no-permission"));
            return;
        }

        waitManager.reload();
        sender.sendMessage(waitManager.formatCommandMessage("messages.commands.reloaded"));
    }

    private void handleModes(CommandSender sender, String[] args) {
        if (!sender.hasPermission(WaitManager.PERMISSION_ADMIN)) {
            sender.sendMessage(waitManager.formatCommandMessage("messages.commands.no-permission"));
            return;
        }

        if (args.length < 2) {
            sender.sendMessage(waitManager.formatCommandMessageWithFallback(
                    "messages.commands.modes-usage",
                    DEFAULT_MODES_USAGE
            ));
            return;
        }

        String mode = args[1].toLowerCase(Locale.ROOT);
        switch (mode) {
            case "auto" -> {
                boolean wasOverridden = waitManager.setAutoMode();
                sender.sendMessage(waitManager.formatCommandMessage(
                        wasOverridden ? "messages.commands.auto-mode" : "messages.commands.already-auto"
                ));
            }
            case "lock" -> {
                boolean changed = waitManager.forceLock();
                sender.sendMessage(waitManager.formatCommandMessage(
                        changed ? "messages.commands.force-locked" : "messages.commands.already-locked"
                ));
            }
            case "unlock" -> {
                boolean changed = waitManager.forceUnlock();
                sender.sendMessage(waitManager.formatCommandMessage(
                        changed ? "messages.commands.force-unlocked" : "messages.commands.already-unlocked"
                ));
            }
            default -> sender.sendMessage(waitManager.formatCommandMessageWithFallback(
                    "messages.commands.modes-usage",
                    DEFAULT_MODES_USAGE
            ));
        }
    }

    @Override
    public @NotNull List<String> onTabComplete(
            @NotNull CommandSender sender,
            @NotNull Command command,
            @NotNull String alias,
            @NotNull String @NotNull [] args
    ) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> suggestions = new ArrayList<>();
            if ("status".startsWith(prefix)) {
                suggestions.add("status");
            }
            if (sender.hasPermission(WaitManager.PERMISSION_ADMIN)) {
                if ("reload".startsWith(prefix)) {
                    suggestions.add("reload");
                }
                if ("modes".startsWith(prefix)) {
                    suggestions.add("modes");
                }
            }
            return suggestions;
        }

        if (args.length == 2
                && args[0].equalsIgnoreCase("modes")
                && sender.hasPermission(WaitManager.PERMISSION_ADMIN)) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            List<String> suggestions = new ArrayList<>();
            if ("auto".startsWith(prefix)) {
                suggestions.add("auto");
            }
            if ("lock".startsWith(prefix)) {
                suggestions.add("lock");
            }
            if ("unlock".startsWith(prefix)) {
                suggestions.add("unlock");
            }
            return suggestions;
        }

        return List.of();
    }
}
