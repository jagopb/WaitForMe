package org.goofert.waitforme;

import org.bukkit.Bukkit;
import org.bukkit.GameRule;
import org.bukkit.World;
import org.bukkit.event.entity.CreatureSpawnEvent;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Freezes daylight cycle, weather cycle, random tick speed, and natural/spawner
 * mob spawning across loaded worlds while the server is locked, restoring the exact
 * saved gamerule values on unlock or plugin disable.
 */
public final class WorldFreezeService {

    private static final Set<CreatureSpawnEvent.SpawnReason> FROZEN_SPAWN_REASONS = EnumSet.of(
            CreatureSpawnEvent.SpawnReason.NATURAL,
            CreatureSpawnEvent.SpawnReason.JOCKEY,
            CreatureSpawnEvent.SpawnReason.SPAWNER,
            CreatureSpawnEvent.SpawnReason.TRIAL_SPAWNER,
            CreatureSpawnEvent.SpawnReason.REINFORCEMENTS,
            CreatureSpawnEvent.SpawnReason.PATROL,
            CreatureSpawnEvent.SpawnReason.RAID,
            CreatureSpawnEvent.SpawnReason.VILLAGE_INVASION,
            CreatureSpawnEvent.SpawnReason.NETHER_PORTAL,
            CreatureSpawnEvent.SpawnReason.LIGHTNING,
            CreatureSpawnEvent.SpawnReason.TRAP,
            CreatureSpawnEvent.SpawnReason.DEFAULT
    );

    private record SavedWorldRules(Boolean daylightCycle, Boolean weatherCycle, Integer randomTickSpeed) {}

    private final Map<UUID, SavedWorldRules> savedRules = new HashMap<>();
    private boolean frozen = false;

    public boolean isFrozen() {
        return frozen;
    }

    /**
     * Freezes all currently loaded worlds, saving their original gamerule values once.
     */
    public void freezeAllWorlds() {
        frozen = true;
        for (World world : Bukkit.getWorlds()) {
            freezeWorld(world);
        }
    }

    /**
     * Freezes a single world if the service is currently in frozen mode.
     */
    public void handleWorldLoad(World world) {
        if (frozen) {
            freezeWorld(world);
        }
    }

    /**
     * Restores a world's saved gamerules before it unloads so it is not persisted frozen.
     */
    public void handleWorldUnload(World world) {
        SavedWorldRules original = savedRules.remove(world.getUID());
        if (original != null) {
            applyRules(world, original);
        }
    }

    /**
     * Restores all saved original gamerule values across all worlds.
     */
    public void restoreAllWorlds() {
        frozen = false;
        for (Map.Entry<UUID, SavedWorldRules> entry : Map.copyOf(savedRules).entrySet()) {
            World world = Bukkit.getWorld(entry.getKey());
            if (world != null) {
                applyRules(world, entry.getValue());
            }
        }
        savedRules.clear();
    }

    public boolean shouldCancelSpawn(CreatureSpawnEvent.SpawnReason reason) {
        return frozen && FROZEN_SPAWN_REASONS.contains(reason);
    }

    private void freezeWorld(World world) {
        UUID worldId = world.getUID();
        if (!savedRules.containsKey(worldId)) {
            Boolean originalDaylight = world.getGameRuleValue(GameRule.DO_DAYLIGHT_CYCLE);
            Boolean originalWeather = world.getGameRuleValue(GameRule.DO_WEATHER_CYCLE);
            Integer originalTickSpeed = world.getGameRuleValue(GameRule.RANDOM_TICK_SPEED);
            savedRules.put(worldId, new SavedWorldRules(originalDaylight, originalWeather, originalTickSpeed));
        }

        world.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, false);
        world.setGameRule(GameRule.DO_WEATHER_CYCLE, false);
        world.setGameRule(GameRule.RANDOM_TICK_SPEED, 0);
    }

    private void applyRules(World world, SavedWorldRules rules) {
        if (rules.daylightCycle() != null) {
            world.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, rules.daylightCycle());
        }
        if (rules.weatherCycle() != null) {
            world.setGameRule(GameRule.DO_WEATHER_CYCLE, rules.weatherCycle());
        }
        if (rules.randomTickSpeed() != null) {
            world.setGameRule(GameRule.RANDOM_TICK_SPEED, rules.randomTickSpeed());
        }
    }
}
