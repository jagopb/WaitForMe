package org.goofert.waitforme;

import org.bstats.bukkit.Metrics;
import org.bstats.charts.SimplePie;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Main entry point for the WaitForMe Paper plugin.
 */
public final class WaitForMe extends JavaPlugin {

    private static final int BSTATS_PLUGIN_ID = 35739;

    private WaitManager waitManager;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        DialogService dialogService = new DialogService();
        WorldFreezeService worldFreezeService = new WorldFreezeService();
        DiscordWebhookService webhookService = new DiscordWebhookService(getLogger());
        PermissionService permissionService = new PermissionService(getLogger());

        this.waitManager = new WaitManager(this, dialogService, worldFreezeService, webhookService, permissionService);
        this.waitManager.initialize();

        getServer().getPluginManager().registerEvents(new LockListener(waitManager), this);

        PluginCommand command = getCommand("waitforme");
        if (command != null) {
            WaitForMeCommand executor = new WaitForMeCommand(waitManager);
            command.setExecutor(executor);
            command.setTabCompleter(executor);
        } else {
            getLogger().warning("Command 'waitforme' is not defined in plugin.yml!");
        }

        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            new WaitForMeExpansion(this, waitManager).register();
            getLogger().info("Registered PlaceholderAPI expansion (%waitforme_*%).");
        }

        Metrics metrics = new Metrics(this, BSTATS_PLUGIN_ID);
        metrics.addCustomChart(new SimplePie("relock_mode", () -> waitManager.getRelockMode().name()));
    }

    @Override
    public void onDisable() {
        if (waitManager != null) {
            waitManager.shutdown();
        }
    }
}
