package org.goofert.waitforme;

import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import io.papermc.paper.connection.PlayerConfigurationConnection;
import io.papermc.paper.dialog.Dialog;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.InvalidKeyException;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Manages WaitForMe configuration, server lock state, configuration-phase waiting
 * connections, grace period countdowns, world freezing, MOTD, Discord webhooks,
 * unlock sounds, and player notifications.
 */
public final class WaitManager {

    public static final String PERMISSION_BYPASS = "waitforme.bypass";
    public static final String PERMISSION_ADMIN = "waitforme.admin";

    private static final Title.Times UNLOCK_TITLE_TIMES = Title.Times.times(
            Duration.ofMillis(350),
            Duration.ofSeconds(3),
            Duration.ofMillis(750)
    );

    public enum ServerState {
        LOCKED,
        UNLOCKED,
        GRACE_PERIOD
    }

    public enum RelockMode {
        BELOW_MIN,
        EMPTY,
        NEVER
    }

    public enum OverrideMode {
        AUTO,
        FORCE_LOCKED,
        FORCE_UNLOCKED
    }

    private enum WaitMode {
        INITIAL_CONFIGURE,
        RECONFIGURE
    }

    private record WaitOutcome(boolean disconnected, Component disconnectReason) {
        private static final WaitOutcome RELEASED = new WaitOutcome(false, null);
    }

    private record WaitingConnection(
            UUID playerId,
            String playerName,
            PlayerConfigurationConnection connection,
            WaitMode mode,
            CompletableFuture<WaitOutcome> releaseFuture
    ) {}

    private final WaitForMe plugin;
    private final DialogService dialogService;
    private final WorldFreezeService worldFreezeService;
    private final DiscordWebhookService webhookService;
    private final PermissionService permissionService;
    private final MiniMessage miniMessage = MiniMessage.miniMessage();

    private volatile int minPlayers;
    private int gracePeriodSeconds;
    private boolean countBypassedPlayers;
    private volatile RelockMode relockMode = RelockMode.BELOW_MIN;
    private boolean worldFreezeEnabled = true;

    private volatile boolean motdEnabled;
    private volatile String lockedMotdTemplate = "";
    private volatile String emptyPlayersFallback = "None";

    private boolean unlockSoundEnabled;
    private Key unlockSoundKey;
    private float unlockSoundVolume = 1.0f;
    private float unlockSoundPitch = 1.0f;

    private boolean discordWebhookEnabled;
    private String discordWebhookUrl = "";
    private String discordPlayerWaitingTemplate = "";
    private String discordServerUnlockedTemplate = "";

    private volatile ServerState state = ServerState.LOCKED;
    private volatile OverrideMode overrideMode = OverrideMode.AUTO;
    private BukkitTask graceTask;
    private BossBar graceBossBar;
    private int graceTotalSeconds;
    private int graceRemainingSeconds;

    private volatile int cachedActiveCount = 0;
    private volatile String cachedWaitingPlayersText = "None";

    private final Map<UUID, WaitingConnection> waitingConnections = new LinkedHashMap<>();
    private final Map<UUID, CompletableFuture<WaitOutcome>> activeHoldFutures = new ConcurrentHashMap<>();
    private final Map<UUID, String> reenteringPlayers = new LinkedHashMap<>();
    private final Map<UUID, Boolean> knownBypassCache = new HashMap<>();
    private final Map<UUID, Integer> pendingUnlockAnnouncements = new HashMap<>();

    public WaitManager(
            WaitForMe plugin,
            DialogService dialogService,
            WorldFreezeService worldFreezeService,
            DiscordWebhookService webhookService,
            PermissionService permissionService
    ) {
        this.plugin = plugin;
        this.dialogService = dialogService;
        this.worldFreezeService = worldFreezeService;
        this.webhookService = webhookService;
        this.permissionService = permissionService;
        loadConfigValues();
    }

    /**
     * Initializes server state when the plugin enables.
     */
    public void initialize() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            knownBypassCache.put(player.getUniqueId(), isBypassed(player));
        }

        int current = getActivePlayerCount(null);
        if (current >= minPlayers) {
            state = ServerState.UNLOCKED;
            syncWorldFreeze();
        } else {
            state = ServerState.LOCKED;
            syncWorldFreeze();
            if (!getLockedOnlinePlayers(null).isEmpty()) {
                lockServer(null, current, false);
            }
        }
        updatePingSnapshot(null);
    }

    /**
     * Reloads config.yml and immediately re-evaluates the lock state.
     */
    public void reload() {
        plugin.reloadConfig();
        loadConfigValues();
        for (Player player : Bukkit.getOnlinePlayers()) {
            knownBypassCache.put(player.getUniqueId(), isBypassed(player));
        }
        reevaluateState();
        syncWorldFreeze();
        updatePingSnapshot(null);
    }

    /**
     * Cleans up scheduled tasks, BossBars, held configuration connections, open dialogs,
     * and restores any frozen world gamerules on plugin disable.
     */
    public void shutdown() {
        cancelGracePeriodInternal();
        worldFreezeService.restoreAllWorlds();

        for (WaitingConnection waiting : List.copyOf(waitingConnections.values())) {
            dialogService.closeWaitingDialog(waiting.connection());
            if (waiting.releaseFuture() != null) {
                waiting.releaseFuture().complete(WaitOutcome.RELEASED);
            } else if (DialogService.isConnectionActive(waiting.connection())) {
                try {
                    waiting.connection().completeReconfiguration();
                } catch (Exception ignored) {
                    // Best-effort release during shutdown.
                }
            }
        }
        for (CompletableFuture<WaitOutcome> future : activeHoldFutures.values()) {
            future.complete(WaitOutcome.RELEASED);
        }
        activeHoldFutures.clear();
        waitingConnections.clear();
        reenteringPlayers.clear();
        pendingUnlockAnnouncements.clear();
        dialogService.closeAllPlayerDialogs();
    }

    private void loadConfigValues() {
        FileConfiguration config = plugin.getConfig();
        this.minPlayers = Math.max(1, config.getInt("min-players", 2));
        this.gracePeriodSeconds = Math.max(0, config.getInt("grace-period-seconds", 60));
        this.countBypassedPlayers = config.getBoolean("count-bypassed-players", true);
        this.relockMode = parseRelockMode(config.getString("relock-mode", RelockMode.BELOW_MIN.name()));
        this.worldFreezeEnabled = config.getBoolean("world-freeze", true);

        this.motdEnabled = config.getBoolean("motd.enabled", false);
        this.lockedMotdTemplate = config.getString("motd.locked-motd", "");
        this.emptyPlayersFallback = config.getString("messages.dialog.empty-players", "None");

        this.unlockSoundEnabled = config.getBoolean("unlock-sound.enabled", true);
        this.unlockSoundVolume = (float) Math.max(0.0, config.getDouble("unlock-sound.volume", 1.0));
        this.unlockSoundPitch = (float) Math.clamp(config.getDouble("unlock-sound.pitch", 1.0), 0.5, 2.0);
        this.unlockSoundKey = parseSoundKey(config.getString("unlock-sound.sound", "entity.player.levelup"));

        this.discordWebhookEnabled = config.getBoolean("discord-webhook.enabled", false);
        this.discordWebhookUrl = config.getString("discord-webhook.url", "");
        this.discordPlayerWaitingTemplate = config.getString(
                "discord-webhook.player-waiting",
                "{player} is waiting to play! ({current}/{required})"
        );
        this.discordServerUnlockedTemplate = config.getString(
                "discord-webhook.server-unlocked",
                "Server unlocked! ({current}/{required})"
        );
    }

    private RelockMode parseRelockMode(String rawMode) {
        if (rawMode == null || rawMode.isBlank()) {
            return RelockMode.BELOW_MIN;
        }
        String normalized = rawMode.trim().toUpperCase(Locale.ROOT);
        try {
            return RelockMode.valueOf(normalized);
        } catch (IllegalArgumentException ex) {
            plugin.getLogger().warning("Invalid relock-mode '" + rawMode
                    + "' in config.yml; falling back to BELOW_MIN (valid values: BELOW_MIN, EMPTY, NEVER).");
            return RelockMode.BELOW_MIN;
        }
    }

    private Key parseSoundKey(String rawSound) {
        if (rawSound == null || rawSound.isBlank()) {
            return null;
        }
        try {
            return Key.key(rawSound.trim().toLowerCase(Locale.ROOT));
        } catch (InvalidKeyException ex) {
            plugin.getLogger().warning("Invalid unlock-sound key '" + rawSound + "'; unlock sound will be skipped.");
            return null;
        }
    }

    public ServerState getState() {
        return state;
    }

    public RelockMode getRelockMode() {
        return relockMode;
    }

    public OverrideMode getOverrideMode() {
        return overrideMode;
    }

    public int getMinPlayers() {
        return minPlayers;
    }

    public int getGracePeriodSeconds() {
        return gracePeriodSeconds;
    }

    public int getGraceRemainingSeconds() {
        return graceRemainingSeconds;
    }

    public boolean isBypassed(Player player) {
        return permissionService.hasBypass(player);
    }

    public boolean isPlayerLocked(Player player) {
        return state == ServerState.LOCKED && !isBypassed(player);
    }

    public boolean shouldCancelCreatureSpawn(CreatureSpawnEvent.SpawnReason reason) {
        return worldFreezeEnabled && state == ServerState.LOCKED && worldFreezeService.shouldCancelSpawn(reason);
    }

    public void handleWorldLoad(World world) {
        worldFreezeService.handleWorldLoad(world);
    }

    public void handleWorldUnload(World world) {
        worldFreezeService.handleWorldUnload(world);
    }

    /**
     * Sets {@link OverrideMode#FORCE_UNLOCKED}, immediately unlocking the server,
     * releasing all waiting players, and cancelling any active grace period.
     *
     * @return true if the override or server state changed, false if already force-unlocked
     */
    public boolean forceUnlock() {
        boolean alreadyForced = overrideMode == OverrideMode.FORCE_UNLOCKED && state == ServerState.UNLOCKED;
        overrideMode = OverrideMode.FORCE_UNLOCKED;

        if (state == ServerState.UNLOCKED) {
            updatePingSnapshot(null);
            return !alreadyForced;
        }

        int current = getActivePlayerCount(null);
        if (state == ServerState.GRACE_PERIOD) {
            cancelGracePeriodAndUnlock(current, true);
        } else {
            unlockServer(current);
        }
        return true;
    }

    /**
     * Sets {@link OverrideMode#FORCE_LOCKED}, immediately cancelling any grace period
     * and keeping the server locked regardless of player count until reset via {@link #setAutoMode()}.
     *
     * @return true if the override or server state changed, false if already force-locked
     */
    public boolean forceLock() {
        boolean alreadyForced = overrideMode == OverrideMode.FORCE_LOCKED && state == ServerState.LOCKED;
        overrideMode = OverrideMode.FORCE_LOCKED;

        if (state == ServerState.LOCKED) {
            syncWorldFreeze();
            refreshWaitingDialogs(getActivePlayerCount(null));
            updatePingSnapshot(null);
            return !alreadyForced;
        }

        lockServer(null, getActivePlayerCount(null), false);
        return true;
    }

    /**
     * Resets the override back to {@link OverrideMode#AUTO} and immediately re-evaluates
     * the lock state based on current player count and {@code relock-mode}.
     *
     * @return true if an active manual override was cleared, false if already in AUTO mode
     */
    public boolean setAutoMode() {
        boolean wasOverridden = overrideMode != OverrideMode.AUTO;
        overrideMode = OverrideMode.AUTO;
        reevaluateState();
        syncWorldFreeze();
        updatePingSnapshot(null);
        return wasOverridden;
    }

    /**
     * Handles dynamic MOTD updates on server list ping when locked.
     * Safe to invoke from Netty/async ping threads.
     */
    public void handleServerListPing(PaperServerListPingEvent event) {
        if (!motdEnabled || state != ServerState.LOCKED) {
            return;
        }
        String template = lockedMotdTemplate;
        if (template == null || template.isEmpty()) {
            return;
        }
        String substituted = template
                .replace("{current}", String.valueOf(cachedActiveCount))
                .replace("{required}", String.valueOf(minPlayers));
        Component motd = miniMessage.deserialize(substituted)
                .replaceText(TextReplacementConfig.builder()
                        .matchLiteral("{players}")
                        .replacement(cachedWaitingPlayersText)
                        .build());
        event.motd(motd);
    }

    /**
     * Returns a comma-separated list of usernames currently waiting in the queue,
     * or the configured fallback (default: "None") if nobody is waiting.
     */
    public String getWaitingPlayersText() {
        return getWaitingPlayersText(null);
    }

    private String getWaitingPlayersText(UUID excludedPlayerId) {
        Map<UUID, String> names = new LinkedHashMap<>();

        for (WaitingConnection waiting : waitingConnections.values()) {
            UUID uuid = waiting.playerId();
            if (uuid.equals(excludedPlayerId) || !DialogService.isConnectionActive(waiting.connection())) {
                continue;
            }
            names.put(uuid, waiting.playerName());
        }

        for (Map.Entry<UUID, String> entry : reenteringPlayers.entrySet()) {
            if (entry.getKey().equals(excludedPlayerId)) {
                continue;
            }
            names.putIfAbsent(entry.getKey(), entry.getValue());
        }

        if (state == ServerState.LOCKED) {
            for (Player player : getLockedOnlinePlayers(excludedPlayerId)) {
                names.putIfAbsent(player.getUniqueId(), player.getName());
            }
        }

        if (names.isEmpty()) {
            return emptyPlayersFallback;
        }
        return String.join(", ", names.values());
    }

    private void updatePingSnapshot(UUID excludedPlayerId) {
        this.cachedActiveCount = getActivePlayerCount(excludedPlayerId);
        this.cachedWaitingPlayersText = getWaitingPlayersText(excludedPlayerId);
    }

    private void syncWorldFreeze() {
        if (worldFreezeEnabled && state == ServerState.LOCKED) {
            worldFreezeService.freezeAllWorlds();
        } else {
            worldFreezeService.restoreAllWorlds();
        }
    }

    /**
     * Counts all active players (online + configuration-phase waiting + re-entering)
     * eligible toward the minimum player threshold.
     *
     * @param excludedPlayerId optional player UUID to exclude (e.g., during PlayerQuitEvent)
     */
    public int getActivePlayerCount(UUID excludedPlayerId) {
        return countActivePlayers(excludedPlayerId, null, false);
    }

    private int countActivePlayers(UUID excludedPlayerId, UUID additionalPlayerId, boolean additionalBypassed) {
        Map<UUID, Boolean> participants = new HashMap<>();

        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID uuid = player.getUniqueId();
            if (uuid.equals(excludedPlayerId)) {
                continue;
            }
            boolean bypassed = isBypassed(player);
            knownBypassCache.put(uuid, bypassed);
            participants.put(uuid, bypassed);
        }

        for (WaitingConnection waiting : waitingConnections.values()) {
            UUID uuid = waiting.playerId();
            if (uuid.equals(excludedPlayerId) || !DialogService.isConnectionActive(waiting.connection())) {
                continue;
            }
            participants.putIfAbsent(uuid, knownBypassCache.getOrDefault(uuid, false));
        }

        for (UUID uuid : reenteringPlayers.keySet()) {
            if (uuid.equals(excludedPlayerId)) {
                continue;
            }
            participants.putIfAbsent(uuid, knownBypassCache.getOrDefault(uuid, false));
        }

        if (additionalPlayerId != null && !additionalPlayerId.equals(excludedPlayerId)) {
            participants.put(additionalPlayerId, additionalBypassed);
        }

        int count = 0;
        for (boolean bypassed : participants.values()) {
            if (countBypassedPlayers || !bypassed) {
                count++;
            }
        }
        return count;
    }

    private int getTotalConnectedCount(UUID excludedPlayerId) {
        Set<UUID> connected = new HashSet<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!player.getUniqueId().equals(excludedPlayerId)) {
                connected.add(player.getUniqueId());
            }
        }
        for (WaitingConnection waiting : waitingConnections.values()) {
            if (!waiting.playerId().equals(excludedPlayerId) && DialogService.isConnectionActive(waiting.connection())) {
                connected.add(waiting.playerId());
            }
        }
        for (UUID uuid : reenteringPlayers.keySet()) {
            if (!uuid.equals(excludedPlayerId)) {
                connected.add(uuid);
            }
        }
        return connected.size();
    }

    private List<Player> getLockedOnlinePlayers(UUID excludedPlayerId) {
        List<Player> locked = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (excludedPlayerId != null && player.getUniqueId().equals(excludedPlayerId)) {
                continue;
            }
            if (!isBypassed(player)) {
                locked.add(player);
            }
        }
        return locked;
    }

    private static String resolveConnectionName(PlayerConfigurationConnection connection, UUID uuid) {
        String name = connection.getProfile().getName();
        if (name != null && !name.isBlank()) {
            return name;
        }
        String offlineName = Bukkit.getOfflinePlayer(uuid).getName();
        return (offlineName != null && !offlineName.isBlank()) ? offlineName : "Player";
    }

    /**
     * Handles an incoming connection during AsyncPlayerConnectionConfigureEvent.
     * Runs on an async thread and blocks while the server is locked until enough
     * players are waiting or the client disconnects.
     */
    public void handleAsyncConfigure(PlayerConfigurationConnection connection) {
        if (!plugin.isEnabled()) {
            return;
        }
        UUID uuid = connection.getProfile().getId();
        if (uuid == null) {
            return;
        }

        // Resolve waitforme.bypass off the main thread while locked (uses LuckPerms if present,
        // otherwise falls back to the plugin.yml permission default).
        boolean bypassed = state == ServerState.LOCKED && permissionService.hasBypassAsync(uuid);

        CompletableFuture<WaitOutcome> holdFuture;
        try {
            holdFuture = plugin.getServer().getScheduler()
                    .callSyncMethod(plugin, () -> evaluateConfigureJoinOnMainThread(uuid, connection, bypassed))
                    .get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        } catch (ExecutionException e) {
            plugin.getLogger().warning("Failed to evaluate connecting player " + uuid + ": " + e.getMessage());
            return;
        }

        if (holdFuture == null) {
            return;
        }

        WaitOutcome outcome = null;
        try {
            while (!holdFuture.isDone()) {
                if (!plugin.isEnabled() || !DialogService.isConnectionActive(connection)) {
                    break;
                }
                try {
                    outcome = holdFuture.get(250, TimeUnit.MILLISECONDS);
                } catch (TimeoutException ignored) {
                    // Continue waiting while connected.
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (ExecutionException e) {
                    break;
                }
            }
            if (outcome == null && holdFuture.isDone()) {
                outcome = holdFuture.getNow(WaitOutcome.RELEASED);
            }
            if (outcome != null && outcome.disconnected() && DialogService.isConnectionActive(connection)) {
                Component reason = outcome.disconnectReason() != null
                        ? outcome.disconnectReason()
                        : Component.empty();
                connection.disconnect(reason);
            }
        } finally {
            activeHoldFutures.remove(uuid, holdFuture);
            if (plugin.isEnabled() && !holdFuture.isDone()) {
                plugin.getServer().getScheduler().runTask(plugin, () -> handleWaitingDisconnect(uuid));
            }
        }
    }

    private CompletableFuture<WaitOutcome> evaluateConfigureJoinOnMainThread(
            UUID uuid,
            PlayerConfigurationConnection connection,
            boolean bypassed
    ) {
        reenteringPlayers.remove(uuid);
        knownBypassCache.put(uuid, bypassed);

        if (state != ServerState.LOCKED) {
            return null;
        }

        int current = countActivePlayers(null, uuid, bypassed);
        if (overrideMode == OverrideMode.AUTO && current >= minPlayers) {
            pendingUnlockAnnouncements.put(uuid, current);
            unlockServer(current);
            return null;
        }

        if (bypassed) {
            if (countBypassedPlayers) {
                refreshWaitingDialogs(current);
                this.cachedActiveCount = current;
            }
            return null;
        }

        // Replace any stale waiting entry for this UUID cleanly.
        WaitingConnection previous = waitingConnections.remove(uuid);
        if (previous != null && previous.releaseFuture() != null) {
            previous.releaseFuture().complete(WaitOutcome.RELEASED);
        }

        String playerName = resolveConnectionName(connection, uuid);
        CompletableFuture<WaitOutcome> releaseFuture = new CompletableFuture<>();
        activeHoldFutures.put(uuid, releaseFuture);
        waitingConnections.put(uuid, new WaitingConnection(uuid, playerName, connection, WaitMode.INITIAL_CONFIGURE, releaseFuture));

        int updatedCurrent = getActivePlayerCount(null);
        refreshWaitingDialogs(updatedCurrent);
        updatePingSnapshot(null);
        notifyDiscordPlayerWaiting(playerName, updatedCurrent);
        return releaseFuture;
    }

    /**
     * Handles a player who was sent back into the configuration phase via reenterConfiguration().
     */
    public void handlePlayerReconfigure(PlayerConfigurationConnection connection) {
        if (!plugin.isEnabled()) {
            return;
        }
        if (!Bukkit.isPrimaryThread()) {
            plugin.getServer().getScheduler().runTask(plugin, () -> handlePlayerReconfigure(connection));
            return;
        }

        UUID uuid = connection.getProfile().getId();
        if (uuid == null) {
            return;
        }

        String reenteringName = reenteringPlayers.remove(uuid);
        if (reenteringName == null) {
            // Reconfiguration was not initiated by WaitForMe; do not interfere.
            return;
        }

        if (!DialogService.isConnectionActive(connection)) {
            if (state == ServerState.LOCKED) {
                refreshWaitingDialogs(getActivePlayerCount(null));
            }
            updatePingSnapshot(null);
            return;
        }

        boolean bypassed = knownBypassCache.getOrDefault(uuid, false);
        if (state != ServerState.LOCKED || bypassed) {
            connection.completeReconfiguration();
            scheduleFallbackUnlockAnnouncement(uuid, getActivePlayerCount(null));
            updatePingSnapshot(null);
            return;
        }

        String playerName = !reenteringName.isBlank() ? reenteringName : resolveConnectionName(connection, uuid);
        waitingConnections.put(uuid, new WaitingConnection(uuid, playerName, connection, WaitMode.RECONFIGURE, null));

        int current = getActivePlayerCount(null);
        if (overrideMode == OverrideMode.AUTO && current >= minPlayers) {
            unlockServer(current);
            return;
        }

        refreshWaitingDialogs(current);
        updatePingSnapshot(null);
    }

    /**
     * Handles clicking the custom Disconnect button on a configuration-phase waiting dialog.
     * Removes the player from the queue, refreshes remaining dialogs, disconnects the
     * {@link PlayerConfigurationConnection} directly, and immediately unblocks any
     * AsyncPlayerConnectionConfigureEvent hold.
     */
    private void handleConfigDisconnect(UUID uuid, PlayerConfigurationConnection connection, Component fallbackReason) {
        if (!Bukkit.isPrimaryThread()) {
            dialogService.closeWaitingDialog(connection);
            if (DialogService.isConnectionActive(connection)) {
                connection.disconnect(fallbackReason);
            }
            CompletableFuture<WaitOutcome> holdFuture = activeHoldFutures.remove(uuid);
            if (holdFuture != null) {
                holdFuture.complete(new WaitOutcome(true, fallbackReason));
            }
            if (plugin.isEnabled()) {
                plugin.getServer().getScheduler().runTask(plugin, () -> handleWaitingDisconnect(uuid));
            }
            return;
        }

        int currentBefore = getActivePlayerCount(null);
        Component disconnectReason = formatMessage("messages.dialog.disconnect-reason", currentBefore, 0);

        reenteringPlayers.remove(uuid);
        pendingUnlockAnnouncements.remove(uuid);
        WaitingConnection removed = waitingConnections.remove(uuid);
        CompletableFuture<WaitOutcome> holdFuture = activeHoldFutures.remove(uuid);
        if (holdFuture == null && removed != null) {
            holdFuture = removed.releaseFuture();
        }

        if (state == ServerState.LOCKED) {
            refreshWaitingDialogs(getActivePlayerCount(null));
        }
        updatePingSnapshot(null);

        dialogService.closeWaitingDialog(connection);
        if (DialogService.isConnectionActive(connection)) {
            connection.disconnect(disconnectReason);
        }

        if (holdFuture != null) {
            holdFuture.complete(new WaitOutcome(true, disconnectReason));
        }
    }

    /**
     * Handles connection close events (including clients closing or clicking Minecraft's
     * built-in disconnect button during configuration phase).
     */
    public void handleConnectionClose(UUID playerId) {
        if (playerId == null || !plugin.isEnabled()) {
            return;
        }

        CompletableFuture<WaitOutcome> holdFuture = activeHoldFutures.remove(playerId);
        if (holdFuture != null) {
            holdFuture.complete(WaitOutcome.RELEASED);
        }

        if (!Bukkit.isPrimaryThread()) {
            plugin.getServer().getScheduler().runTask(plugin, () -> handleWaitingDisconnect(playerId));
            return;
        }
        handleWaitingDisconnect(playerId);
    }

    private void handleWaitingDisconnect(UUID playerId) {
        boolean wasTracked = reenteringPlayers.remove(playerId) != null;
        pendingUnlockAnnouncements.remove(playerId);

        CompletableFuture<WaitOutcome> holdFuture = activeHoldFutures.remove(playerId);
        if (holdFuture != null) {
            wasTracked = true;
            holdFuture.complete(WaitOutcome.RELEASED);
        }

        WaitingConnection removed = waitingConnections.remove(playerId);
        if (removed != null) {
            wasTracked = true;
            if (removed.releaseFuture() != null) {
                removed.releaseFuture().complete(WaitOutcome.RELEASED);
            }
        }

        if (wasTracked && state == ServerState.LOCKED) {
            refreshWaitingDialogs(getActivePlayerCount(null));
        }
        updatePingSnapshot(null);
    }

    /**
     * Handles a player joining the Play phase.
     */
    public void handlePlayerJoin(Player joining) {
        UUID joiningId = joining.getUniqueId();
        boolean bypassed = isBypassed(joining);
        knownBypassCache.put(joiningId, bypassed);
        reenteringPlayers.remove(joiningId);
        activeHoldFutures.remove(joiningId);

        WaitingConnection stale = waitingConnections.remove(joiningId);
        if (stale != null && stale.releaseFuture() != null) {
            stale.releaseFuture().complete(WaitOutcome.RELEASED);
        }

        int current = getActivePlayerCount(null);

        Integer unlockedCount = pendingUnlockAnnouncements.remove(joiningId);
        if (unlockedCount != null) {
            sendUnlockAnnouncement(joining, Math.max(unlockedCount, current));
        }

        switch (state) {
            case LOCKED -> {
                if (overrideMode == OverrideMode.AUTO && current >= minPlayers) {
                    unlockServer(current);
                } else if (!bypassed) {
                    transitionPlayerToConfiguration(joining, current);
                } else if (countBypassedPlayers) {
                    refreshWaitingDialogs(current);
                }
            }
            case GRACE_PERIOD -> {
                if (overrideMode == OverrideMode.FORCE_LOCKED) {
                    lockServer(null, current, false);
                } else if (overrideMode == OverrideMode.FORCE_UNLOCKED || current >= minPlayers) {
                    cancelGracePeriodAndUnlock(current, false);
                } else {
                    updateGraceBossBar(current);
                    if (graceBossBar != null && !bypassed) {
                        joining.showBossBar(graceBossBar);
                    }
                }
            }
            case UNLOCKED -> {
                // Already unlocked.
            }
        }
        updatePingSnapshot(null);
    }

    /**
     * Handles a player leaving the Play phase.
     */
    public void handlePlayerQuit(Player quitting) {
        UUID quittingId = quitting.getUniqueId();
        dialogService.untrackPlayer(quittingId);
        if (graceBossBar != null) {
            quitting.hideBossBar(graceBossBar);
        }

        // If this player is transitioning into configuration waiting state, do not treat as a server disconnect.
        if (reenteringPlayers.containsKey(quittingId) || waitingConnections.containsKey(quittingId)) {
            return;
        }

        pendingUnlockAnnouncements.remove(quittingId);
        int current = getActivePlayerCount(quittingId);
        int totalRemaining = getTotalConnectedCount(quittingId);

        switch (state) {
            case UNLOCKED -> {
                if (overrideMode == OverrideMode.FORCE_UNLOCKED) {
                    // Manual force-unlock override stays active until reset via /waitforme modes auto or /waitforme modes lock.
                    break;
                }
                switch (relockMode) {
                    case NEVER -> {
                        // Once unlocked, stay permanently unlocked for the rest of the server session.
                    }
                    case EMPTY -> {
                        if (current == 0 || totalRemaining == 0) {
                            cancelGracePeriodInternal();
                            if (totalRemaining == 0) {
                                state = ServerState.LOCKED;
                                syncWorldFreeze();
                            } else {
                                lockServer(quittingId, 0, false);
                            }
                        }
                    }
                    case BELOW_MIN -> {
                        if (totalRemaining == 0) {
                            cancelGracePeriodInternal();
                            state = ServerState.LOCKED;
                            syncWorldFreeze();
                        } else if (current < minPlayers) {
                            if (gracePeriodSeconds <= 0) {
                                lockServer(quittingId, current, false);
                            } else {
                                startGracePeriod(quittingId, current);
                            }
                        }
                    }
                }
            }
            case GRACE_PERIOD -> {
                if (overrideMode == OverrideMode.FORCE_UNLOCKED) {
                    cancelGracePeriodInternal();
                    state = ServerState.UNLOCKED;
                    syncWorldFreeze();
                    break;
                }
                if (overrideMode == OverrideMode.FORCE_LOCKED) {
                    cancelGracePeriodInternal();
                    if (totalRemaining == 0) {
                        state = ServerState.LOCKED;
                        syncWorldFreeze();
                    } else {
                        lockServer(quittingId, current, false);
                    }
                    break;
                }
                switch (relockMode) {
                    case NEVER -> {
                        cancelGracePeriodInternal();
                        state = ServerState.UNLOCKED;
                        syncWorldFreeze();
                    }
                    case EMPTY -> {
                        cancelGracePeriodInternal();
                        if (current == 0 || totalRemaining == 0) {
                            if (totalRemaining == 0) {
                                state = ServerState.LOCKED;
                                syncWorldFreeze();
                            } else {
                                lockServer(quittingId, 0, false);
                            }
                        } else {
                            state = ServerState.UNLOCKED;
                            syncWorldFreeze();
                        }
                    }
                    case BELOW_MIN -> {
                        if (totalRemaining == 0) {
                            cancelGracePeriodInternal();
                            state = ServerState.LOCKED;
                            syncWorldFreeze();
                        } else if (current >= minPlayers) {
                            cancelGracePeriodAndUnlock(current, false);
                        } else {
                            updateGraceBossBar(current);
                        }
                    }
                }
            }
            case LOCKED -> {
                if (totalRemaining > 0) {
                    refreshWaitingDialogs(current, quittingId);
                }
            }
        }
        updatePingSnapshot(quittingId);
    }

    /**
     * Re-shows the waiting dialog after respawn if a locked fallback player is still in-game.
     */
    public void handlePlayerRespawn(Player player) {
        if (!isPlayerLocked(player)) {
            return;
        }
        UUID playerId = player.getUniqueId();
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            Player fresh = Bukkit.getPlayer(playerId);
            if (fresh != null && fresh.isOnline() && isPlayerLocked(fresh)) {
                transitionPlayerToConfiguration(fresh, getActivePlayerCount(null));
            }
        });
    }

    /**
     * Re-evaluates server state immediately after a config reload or override reset.
     */
    private void reevaluateState() {
        int current = getActivePlayerCount(null);
        int totalConnected = getTotalConnectedCount(null);

        if (overrideMode == OverrideMode.FORCE_LOCKED) {
            if (state != ServerState.LOCKED) {
                lockServer(null, current, false);
            } else if (totalConnected > 0) {
                for (Player player : getLockedOnlinePlayers(null)) {
                    transitionPlayerToConfiguration(player, current);
                }
                refreshWaitingDialogs(getActivePlayerCount(null));
            }
            return;
        }

        if (overrideMode == OverrideMode.FORCE_UNLOCKED) {
            if (state == ServerState.LOCKED) {
                unlockServer(current);
            } else if (state == ServerState.GRACE_PERIOD) {
                cancelGracePeriodAndUnlock(current, false);
            }
            return;
        }

        // AUTO mode: evaluate normally based on min-players, relock-mode, and grace-period-seconds.
        if (current >= minPlayers) {
            switch (state) {
                case LOCKED -> unlockServer(current);
                case GRACE_PERIOD -> cancelGracePeriodAndUnlock(current, false);
                case UNLOCKED -> {
                    // Already unlocked.
                }
            }
            return;
        }

        switch (state) {
            case LOCKED -> {
                if (totalConnected == 0) {
                    cancelGracePeriodInternal();
                    return;
                }
                for (Player player : getLockedOnlinePlayers(null)) {
                    transitionPlayerToConfiguration(player, current);
                }
                refreshWaitingDialogs(getActivePlayerCount(null));
            }
            case UNLOCKED -> {
                switch (relockMode) {
                    case NEVER -> {
                        // Permanently unlocked for this server session.
                    }
                    case EMPTY -> {
                        if (current == 0 || totalConnected == 0) {
                            cancelGracePeriodInternal();
                            if (totalConnected == 0) {
                                state = ServerState.LOCKED;
                            } else {
                                lockServer(null, 0, false);
                            }
                        }
                    }
                    case BELOW_MIN -> {
                        if (totalConnected == 0) {
                            cancelGracePeriodInternal();
                            state = ServerState.LOCKED;
                        } else if (gracePeriodSeconds <= 0) {
                            lockServer(null, current, false);
                        } else {
                            startGracePeriod(null, current);
                        }
                    }
                }
            }
            case GRACE_PERIOD -> {
                switch (relockMode) {
                    case NEVER -> {
                        cancelGracePeriodInternal();
                        state = ServerState.UNLOCKED;
                    }
                    case EMPTY -> {
                        cancelGracePeriodInternal();
                        if (current == 0 || totalConnected == 0) {
                            if (totalConnected == 0) {
                                state = ServerState.LOCKED;
                            } else {
                                lockServer(null, 0, false);
                            }
                        } else {
                            state = ServerState.UNLOCKED;
                        }
                    }
                    case BELOW_MIN -> {
                        if (totalConnected == 0) {
                            cancelGracePeriodInternal();
                            state = ServerState.LOCKED;
                        } else if (gracePeriodSeconds <= 0) {
                            cancelGracePeriodInternal();
                            lockServer(null, current, true);
                        } else {
                            graceTotalSeconds = gracePeriodSeconds;
                            if (graceRemainingSeconds > gracePeriodSeconds) {
                                graceRemainingSeconds = gracePeriodSeconds;
                            }
                            syncGraceBossBarViewers(null);
                            updateGraceBossBar(current);
                        }
                    }
                }
            }
        }
    }

    private void unlockServer(int current) {
        cancelGracePeriodInternal();
        state = ServerState.UNLOCKED;
        syncWorldFreeze();
        dialogService.closeAllPlayerDialogs();

        for (Player player : Bukkit.getOnlinePlayers()) {
            pendingUnlockAnnouncements.remove(player.getUniqueId());
            sendUnlockAnnouncement(player, current);
        }

        List<WaitingConnection> toRelease = new ArrayList<>(waitingConnections.values());
        waitingConnections.clear();

        for (WaitingConnection waiting : toRelease) {
            UUID uuid = waiting.playerId();
            activeHoldFutures.remove(uuid);
            pendingUnlockAnnouncements.put(uuid, current);
            dialogService.closeWaitingDialog(waiting.connection());

            if (waiting.mode() == WaitMode.INITIAL_CONFIGURE && waiting.releaseFuture() != null) {
                waiting.releaseFuture().complete(WaitOutcome.RELEASED);
            } else if (waiting.mode() == WaitMode.RECONFIGURE && DialogService.isConnectionActive(waiting.connection())) {
                waiting.connection().completeReconfiguration();
                scheduleFallbackUnlockAnnouncement(uuid, current);
            }
        }

        for (UUID uuid : reenteringPlayers.keySet()) {
            pendingUnlockAnnouncements.put(uuid, current);
        }

        updatePingSnapshot(null);
        notifyDiscordServerUnlocked(current);
    }

    private void scheduleFallbackUnlockAnnouncement(UUID playerId, int unlockCount) {
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            Integer recordedCount = pendingUnlockAnnouncements.remove(playerId);
            if (recordedCount == null) {
                return;
            }
            Player player = Bukkit.getPlayer(playerId);
            if (player != null && player.isOnline()) {
                sendUnlockAnnouncement(player, Math.max(Math.max(recordedCount, unlockCount), getActivePlayerCount(null)));
            }
        }, 10L);
    }

    private void sendUnlockAnnouncement(Player player, int current) {
        Component chatMessage = formatMessage("messages.unlock.chat", current, 0);
        Component titleText = formatMessage("messages.unlock.title", current, 0);
        Component subtitleText = formatMessage("messages.unlock.subtitle", current, 0);
        Title title = Title.title(titleText, subtitleText, UNLOCK_TITLE_TIMES);

        player.sendMessage(chatMessage);
        player.showTitle(title);
        playUnlockSound(player);
    }

    private void playUnlockSound(Player player) {
        if (!unlockSoundEnabled || unlockSoundKey == null || !player.isOnline()) {
            return;
        }
        Sound sound = Sound.sound(unlockSoundKey, Sound.Source.MASTER, unlockSoundVolume, unlockSoundPitch);
        player.playSound(sound, Sound.Emitter.self());
    }

    private void notifyDiscordPlayerWaiting(String playerName, int current) {
        if (!discordWebhookEnabled || discordWebhookUrl.isBlank() || discordPlayerWaitingTemplate.isBlank()) {
            return;
        }
        String content = discordPlayerWaitingTemplate
                .replace("{player}", playerName)
                .replace("{current}", String.valueOf(current))
                .replace("{required}", String.valueOf(minPlayers))
                .replace("{players}", getWaitingPlayersText());
        webhookService.sendAsync(discordWebhookUrl, content);
    }

    private void notifyDiscordServerUnlocked(int current) {
        if (!discordWebhookEnabled || discordWebhookUrl.isBlank() || discordServerUnlockedTemplate.isBlank()) {
            return;
        }
        String content = discordServerUnlockedTemplate
                .replace("{current}", String.valueOf(current))
                .replace("{required}", String.valueOf(minPlayers))
                .replace("{players}", getWaitingPlayersText());
        webhookService.sendAsync(discordWebhookUrl, content);
    }

    private void startGracePeriod(UUID excludedPlayerId, int current) {
        cancelGracePeriodInternal();
        state = ServerState.GRACE_PERIOD;
        syncWorldFreeze();
        graceTotalSeconds = gracePeriodSeconds;
        graceRemainingSeconds = gracePeriodSeconds;

        Component barName = formatMessage("messages.grace-period.bossbar", current, graceRemainingSeconds);
        BossBar.Color color = graceRemainingSeconds <= 10 ? BossBar.Color.RED : BossBar.Color.YELLOW;
        graceBossBar = BossBar.bossBar(barName, 1.0f, color, BossBar.Overlay.PROGRESS);

        Component warningMessage = formatMessage("messages.grace-period.start", current, graceRemainingSeconds);
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (excludedPlayerId != null && player.getUniqueId().equals(excludedPlayerId)) {
                continue;
            }
            if (!isBypassed(player)) {
                player.showBossBar(graceBossBar);
                player.sendMessage(warningMessage);
            }
        }

        graceTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tickGracePeriod, 20L, 20L);
    }

    private void tickGracePeriod() {
        if (state != ServerState.GRACE_PERIOD) {
            cancelGracePeriodInternal();
            return;
        }

        if (overrideMode == OverrideMode.FORCE_UNLOCKED) {
            cancelGracePeriodInternal();
            state = ServerState.UNLOCKED;
            syncWorldFreeze();
            updatePingSnapshot(null);
            return;
        }

        if (overrideMode == OverrideMode.FORCE_LOCKED) {
            cancelGracePeriodInternal();
            lockServer(null, getActivePlayerCount(null), false);
            return;
        }

        if (relockMode == RelockMode.NEVER) {
            cancelGracePeriodInternal();
            state = ServerState.UNLOCKED;
            syncWorldFreeze();
            return;
        }

        int current = getActivePlayerCount(null);
        if (relockMode == RelockMode.EMPTY) {
            cancelGracePeriodInternal();
            if (current == 0 || getTotalConnectedCount(null) == 0) {
                if (getTotalConnectedCount(null) == 0) {
                    state = ServerState.LOCKED;
                    syncWorldFreeze();
                } else {
                    lockServer(null, 0, false);
                }
            } else {
                state = ServerState.UNLOCKED;
                syncWorldFreeze();
            }
            updatePingSnapshot(null);
            return;
        }

        if (current >= minPlayers) {
            cancelGracePeriodAndUnlock(current, false);
            return;
        }

        if (getTotalConnectedCount(null) == 0) {
            cancelGracePeriodInternal();
            state = ServerState.LOCKED;
            syncWorldFreeze();
            updatePingSnapshot(null);
            return;
        }

        graceRemainingSeconds--;
        if (graceRemainingSeconds <= 0) {
            cancelGracePeriodInternal();
            lockServer(null, current, true);
            return;
        }

        updateGraceBossBar(current);
    }

    private void cancelGracePeriodAndUnlock(int current, boolean fromForceUnlock) {
        cancelGracePeriodInternal();
        state = ServerState.UNLOCKED;
        syncWorldFreeze();

        if (fromForceUnlock) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                sendUnlockAnnouncement(player, current);
            }
            notifyDiscordServerUnlocked(current);
        } else {
            Component message = formatMessage("messages.grace-period.cancelled", current, 0);
            for (Player player : Bukkit.getOnlinePlayers()) {
                player.sendMessage(message);
            }
        }
        updatePingSnapshot(null);
    }

    private void lockServer(UUID excludedPlayerId, int current, boolean fromGraceExpiry) {
        cancelGracePeriodInternal();
        state = ServerState.LOCKED;
        syncWorldFreeze();
        clearMobTargetsOnLockedPlayers();

        List<Player> lockedPlayers = getLockedOnlinePlayers(excludedPlayerId);
        Component expiredMessage = fromGraceExpiry ? formatMessage("messages.grace-period.expired", current, 0) : null;

        for (Player player : lockedPlayers) {
            if (expiredMessage != null) {
                player.sendMessage(expiredMessage);
            }
            transitionPlayerToConfiguration(player, current);
        }

        refreshWaitingDialogs(getActivePlayerCount(excludedPlayerId), excludedPlayerId);
        updatePingSnapshot(excludedPlayerId);
    }

    private void transitionPlayerToConfiguration(Player player, int current) {
        if (!player.isOnline() || isBypassed(player)) {
            return;
        }
        UUID uuid = player.getUniqueId();
        knownBypassCache.put(uuid, false);

        if (reenteringPlayers.containsKey(uuid) || waitingConnections.containsKey(uuid)) {
            return;
        }

        reenteringPlayers.put(uuid, player.getName());
        try {
            player.getConnection().reenterConfiguration();
        } catch (Exception ex) {
            reenteringPlayers.remove(uuid);
            plugin.getLogger().warning("Failed to transition " + player.getName()
                    + " back to configuration phase (" + ex.getMessage() + "); showing in-game waiting dialog.");
            dialogService.showWaitingDialog(player, buildPlayerWaitingDialog(player, current));
        }
    }

    private void refreshWaitingDialogs(int current) {
        refreshWaitingDialogs(current, null);
    }

    private void refreshWaitingDialogs(int current, UUID excludedPlayerId) {
        boolean pruned = false;
        Iterator<WaitingConnection> iterator = waitingConnections.values().iterator();
        while (iterator.hasNext()) {
            WaitingConnection waiting = iterator.next();
            if (!DialogService.isConnectionActive(waiting.connection())) {
                iterator.remove();
                activeHoldFutures.remove(waiting.playerId());
                if (waiting.releaseFuture() != null) {
                    waiting.releaseFuture().complete(WaitOutcome.RELEASED);
                }
                pruned = true;
            }
        }

        int effectiveCurrent = pruned ? getActivePlayerCount(excludedPlayerId) : current;
        String waitingPlayers = getWaitingPlayersText(excludedPlayerId);
        Component disconnectReason = formatMessage("messages.dialog.disconnect-reason", effectiveCurrent, 0, waitingPlayers);

        for (WaitingConnection waiting : List.copyOf(waitingConnections.values())) {
            if (excludedPlayerId != null && waiting.playerId().equals(excludedPlayerId)) {
                continue;
            }
            Dialog dialog = dialogService.createWaitingDialog(
                    this,
                    effectiveCurrent,
                    waitingPlayers,
                    () -> handleConfigDisconnect(waiting.playerId(), waiting.connection(), disconnectReason)
            );
            dialogService.showWaitingDialog(waiting.connection(), dialog);
        }

        Map<Player, Dialog> fallbackInGame = new LinkedHashMap<>();
        for (Player player : getLockedOnlinePlayers(excludedPlayerId)) {
            UUID uuid = player.getUniqueId();
            if (!reenteringPlayers.containsKey(uuid) && !waitingConnections.containsKey(uuid)) {
                fallbackInGame.put(player, buildPlayerWaitingDialog(player, effectiveCurrent));
            }
        }
        dialogService.syncPlayerDialogs(fallbackInGame);
    }

    private Dialog buildPlayerWaitingDialog(Player player, int current) {
        String waitingPlayers = getWaitingPlayersText();
        UUID playerId = player.getUniqueId();
        return dialogService.createWaitingDialog(this, current, waitingPlayers, () -> {
            Runnable kickTask = () -> {
                Player fresh = Bukkit.getPlayer(playerId);
                if (fresh != null && fresh.isOnline()) {
                    Component reason = formatMessage("messages.dialog.disconnect-reason", getActivePlayerCount(null), 0);
                    fresh.kick(reason, PlayerKickEvent.Cause.PLUGIN);
                }
            };
            if (Bukkit.isPrimaryThread()) {
                kickTask.run();
            } else {
                plugin.getServer().getScheduler().runTask(plugin, kickTask);
            }
        });
    }

    private void updateGraceBossBar(int current) {
        if (graceBossBar == null) {
            return;
        }
        float progress = Math.clamp(
                (float) graceRemainingSeconds / Math.max(1, graceTotalSeconds),
                BossBar.MIN_PROGRESS,
                BossBar.MAX_PROGRESS
        );
        graceBossBar.name(formatMessage("messages.grace-period.bossbar", current, graceRemainingSeconds));
        graceBossBar.progress(progress);
        graceBossBar.color(graceRemainingSeconds <= 10 ? BossBar.Color.RED : BossBar.Color.YELLOW);
    }

    private void syncGraceBossBarViewers(UUID excludedPlayerId) {
        if (graceBossBar == null) {
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (excludedPlayerId != null && player.getUniqueId().equals(excludedPlayerId)) {
                continue;
            }
            if (isBypassed(player)) {
                player.hideBossBar(graceBossBar);
            } else {
                player.showBossBar(graceBossBar);
            }
        }
    }

    private void cancelGracePeriodInternal() {
        if (graceTask != null) {
            graceTask.cancel();
            graceTask = null;
        }
        if (graceBossBar != null) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                player.hideBossBar(graceBossBar);
            }
            graceBossBar = null;
        }
        graceRemainingSeconds = 0;
        graceTotalSeconds = 0;
    }

    private void clearMobTargetsOnLockedPlayers() {
        for (World world : Bukkit.getWorlds()) {
            for (Mob mob : world.getEntitiesByClass(Mob.class)) {
                if (mob.getTarget() instanceof Player target && isPlayerLocked(target)) {
                    mob.setTarget(null);
                }
            }
        }
    }

    public Component formatMessage(String configPath, int current, int seconds) {
        return formatMessage(configPath, current, seconds, getWaitingPlayersText());
    }

    public Component formatMessage(String configPath, int current, int seconds, String waitingPlayers) {
        String raw = plugin.getConfig().getString(configPath, "");
        if (raw.isEmpty()) {
            return Component.empty();
        }
        return deserializeWithPlaceholders(raw, current, seconds, null, waitingPlayers);
    }

    public Component formatMessageWithFallback(
            String configPath,
            String fallback,
            int current,
            int seconds,
            String waitingPlayers
    ) {
        String raw = plugin.getConfig().getString(configPath, fallback);
        if (raw == null || raw.isEmpty()) {
            return Component.empty();
        }
        return deserializeWithPlaceholders(raw, current, seconds, null, waitingPlayers);
    }

    public Component formatCommandMessage(String configPath) {
        return formatCommandMessageWithFallback(configPath, "");
    }

    public Component formatCommandMessageWithFallback(String configPath, String fallback) {
        int current = getActivePlayerCount(null);
        String raw = plugin.getConfig().getString(configPath, fallback);
        if (raw == null || raw.isEmpty()) {
            return Component.empty();
        }
        return deserializeWithPlaceholders(raw, current, graceRemainingSeconds, getFormattedStateComponent(), getWaitingPlayersText());
    }

    public Component formatStatusMessage() {
        int current = getActivePlayerCount(null);
        String waitingPlayers = getWaitingPlayersText();
        String raw = plugin.getConfig().getString("messages.commands.status", "");
        Component message = raw.isEmpty()
                ? Component.empty()
                : deserializeWithPlaceholders(raw, current, graceRemainingSeconds, getFormattedStateComponent(), waitingPlayers);

        if (!raw.contains("{relock_mode}")) {
            message = message.append(deserializeWithPlaceholders(
                    "\n<gray>Relock mode:</gray> <aqua>{relock_mode}</aqua>",
                    current,
                    graceRemainingSeconds,
                    null,
                    waitingPlayers
            ));
        }
        if (state == ServerState.GRACE_PERIOD) {
            Component extra = formatCommandMessage("messages.commands.status-grace-extra");
            if (!extra.equals(Component.empty())) {
                message = message.append(extra);
            }
        }
        return message;
    }

    private Component deserializeWithPlaceholders(
            String raw,
            int current,
            int seconds,
            Component stateComponent,
            String waitingPlayers
    ) {
        String substituted = raw
                .replace("{current}", String.valueOf(current))
                .replace("{required}", String.valueOf(minPlayers))
                .replace("{seconds}", String.valueOf(seconds))
                .replace("{relock_mode}", relockMode.name());
        Component component = miniMessage.deserialize(substituted);
        if (waitingPlayers != null) {
            component = component.replaceText(TextReplacementConfig.builder()
                    .matchLiteral("{players}")
                    .replacement(waitingPlayers)
                    .build());
        }
        if (stateComponent != null) {
            component = component.replaceText(TextReplacementConfig.builder()
                    .matchLiteral("{state}")
                    .replacement(stateComponent)
                    .build());
        }
        return component;
    }

    public Component getFormattedStateComponent() {
        String path = switch (state) {
            case LOCKED -> "messages.commands.states.locked";
            case UNLOCKED -> "messages.commands.states.unlocked";
            case GRACE_PERIOD -> "messages.commands.states.grace-period";
        };
        String fallback = state.name();
        String raw = plugin.getConfig().getString(path, fallback);
        Component component = miniMessage.deserialize(raw);
        if (overrideMode != OverrideMode.AUTO) {
            String forcedSuffix = plugin.getConfig().getString(
                    "messages.commands.states.forced-suffix",
                    " <gray>(Forced)</gray>"
            );
            if (!forcedSuffix.isEmpty()) {
                component = component.append(miniMessage.deserialize(forcedSuffix));
            }
        }
        return component;
    }
}
