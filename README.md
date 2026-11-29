# WaitForMe

**WaitForMe** is a lightweight Paper plugin for SMP and friend servers that prevents anyone from playing alone. Until a configured minimum number of players are online, gameplay is safely paused behind Paper's native Dialog screen—and if someone logs off mid-session, configurable re-lock modes and a grace period keep everyone safe.

---

## Features

- **Opaque Configuration-Phase Waiting Screen** — Holds joining players in Paper's native **Configuration Phase** (`AsyncPlayerConnectionConfigureEvent`) before spawning them into the world, rendering a solid menu background instead of blurred gameplay.
- **Centered Native Dialog with Waiting Player List** — Uses Paper's `DialogType.multiAction` single-column layout to center the live player count (`Waiting for players ({current}/{required})...`) and who is waiting (`{players}`), with a clean **Disconnect** button right underneath and `Esc` closing disabled.
- **Live Player Count Updates** — Counts both online and waiting connections toward `min-players` and refreshes the dialog immediately whenever anyone joins or disconnects from the queue.
- **Configurable Re-Lock Modes** — Choose whether the server re-locks whenever the count drops below `min-players` (`BELOW_MIN`), only once the server empties (`EMPTY`), or never again for the rest of the server session (`NEVER`).
- **Seamless Grace Period & Re-Locking** — In `BELOW_MIN` mode, dropping below the threshold while unlocked triggers a configurable countdown with an Adventure BossBar warning players to get somewhere safe. When the timer expires, online non-bypassed players transition back into the configuration waiting screen via `reenterConfiguration()`, preserving their exact world state until enough players rejoin.
- **World Freeze While Locked** — Optionally pauses daylight cycle, weather cycle, random tick speed, and natural/spawner mob spawning while locked, automatically saving and restoring each world's original gamerules on unlock and shutdown.
- **Admin Override Commands** — Force lock (`/waitforme modes lock`), force unlock (`/waitforme modes unlock`), or return to automatic mode (`/waitforme modes auto`) at any time, with permission-aware tab completion and a dedicated manual-lock waiting screen.
- **Dynamic Server List MOTD** — Optionally replace the multiplayer server list MOTD while locked with live `{current}`, `{required}`, and `{players}` placeholders.
- **Unlock Sound** — Plays a configurable sound effect to all players when the server unlocks.
- **Optional Discord Webhook** — Asynchronously notifies a Discord channel when someone starts waiting to play or when the server unlocks.
- **Optional PlaceholderAPI Expansion** — Exposes `%waitforme_current%`, `%waitforme_required%`, `%waitforme_state%`, and `%waitforme_players%` when PlaceholderAPI is installed.
- **Defense-in-Depth Protection & Bypass** — Locked players are protected against movement, damage, hunger, mob targeting, block edits, interactions, and item drops/pickups, while `waitforme.bypass` exempts staff or spectators.
- **Full MiniMessage Customization** — Every dialog text, title, chat announcement, BossBar label, MOTD, and command message supports [Adventure MiniMessage](https://docs.advntr.dev/minimessage/format.html).

---

## Requirements

- **Server:** Paper `1.21.7 – 26.3+`
- **Java:** Java `21+`
- **Optional:** [LuckPerms](https://luckperms.net/) (for fine-grained `waitforme.bypass` permissions during the waiting screen) and [PlaceholderAPI](https://www.spigotmc.org/resources/placeholderapi.6245/) (for `%waitforme_*%` placeholders)

---

## Installation

1. Download the latest `WaitForMe-<version>.jar` release (or build it from source below).
2. Drop the `.jar` file into your server's `plugins/` folder.
3. Start or restart your Paper server to generate `plugins/WaitForMe/config.yml`.
4. Edit `plugins/WaitForMe/config.yml` to customize thresholds, re-lock mode, world freeze, MOTD, webhooks, and messages.
5. Run `/waitforme reload` in-game or from console to apply changes immediately.

---

## Commands & Permissions

### Commands

| Command | Aliases | Description | Permission |
| :--- | :--- | :--- | :--- |
| `/waitforme status` | `/wfm status` | Displays the current lock state (including `(Forced)` if a manual override is active), online vs. required player count, and active `relock-mode`. | None |
| `/waitforme reload` | `/wfm reload` | Reloads `config.yml` and immediately re-evaluates the server lock state. | `waitforme.admin` |
| `/waitforme modes auto` | `/wfm modes auto` | Resets any manual lock/unlock override back to automatic mode and immediately re-evaluates the lock state based on player count and `relock-mode`. | `waitforme.admin` |
| `/waitforme modes lock` | `/wfm modes lock` | Immediately locks the server, switches waiting dialogs to the manual-lock message, and keeps the server locked regardless of player count until reset with `/waitforme modes auto` (or `/waitforme modes unlock`). | `waitforme.admin` |
| `/waitforme modes unlock` | `/wfm modes unlock` | Immediately unlocks the server, releases all waiting players, cancels any grace period, and keeps it unlocked regardless of player count until reset with `/waitforme modes auto` (or `/waitforme modes lock`). | `waitforme.admin` |

### Permissions

| Permission | Default | Description |
| :--- | :--- | :--- |
| `waitforme.admin` | `op` | Grants access to `/waitforme reload` and `/waitforme modes <auto|lock|unlock>`. |
| `waitforme.bypass` | `false` | Exempts a player from being locked or shown the waiting dialog. |

> **Note:** `waitforme.bypass` defaults to `false` so server operators are still included in the normal multiplayer wait experience unless explicitly granted the permission. **LuckPerms is optional**—WaitForMe works out of the box using Paper's built-in OP/permission system, and automatically hooks into LuckPerms if installed for fine-grained `waitforme.bypass` control before players spawn into the world.

---

## PlaceholderAPI Placeholders

If [PlaceholderAPI](https://www.spigotmc.org/resources/placeholderapi.6245/) is installed, WaitForMe automatically registers the following placeholders:

| Placeholder | Description |
| :--- | :--- |
| `%waitforme_current%` | Current counted players (online + waiting in configuration phase). |
| `%waitforme_required%` | Configured `min-players` threshold. |
| `%waitforme_state%` | Current lock state (`LOCKED`, `UNLOCKED`, or `GRACE_PERIOD`). |
| `%waitforme_players%` | Comma-separated list of waiting player usernames (or `messages.dialog.empty-players` if none). |

---

## Configuration (`config.yml`)

### Re-Lock Modes (`relock-mode`)

The `relock-mode` setting controls when (or if) the server re-locks after it has unlocked (parsed case-insensitively; invalid values fall back to `BELOW_MIN` with a console warning):

| Mode | Behavior |
| :--- | :--- |
| `BELOW_MIN` *(default)* | When unlocked and the counted player total drops below `min-players`, starts the `grace-period-seconds` countdown (or re-locks immediately if `0`), then re-locks the server. |
| `EMPTY` | Once unlocked, keeps the server unlocked even if the count drops below `min-players` (ignoring `grace-period-seconds`). Only re-locks when `0` counted players remain online so the next play session requires `min-players` again. |
| `NEVER` | Once the server unlocks for the first time, keeps it permanently unlocked for the rest of the server session (until a full server restart), even if everyone disconnects or `/waitforme reload` is run. |

### Full `config.yml` Reference

All messages support [MiniMessage](https://docs.advntr.dev/minimessage/format.html) tags and the curly-brace placeholders `{current}`, `{required}`, `{seconds}` (grace period), `{players}` (waiting usernames), `{player}` (Discord `player-waiting`), `{state}` (command output), and `{relock_mode}` (command output).

```yaml
# Minimum number of active players required to unlock gameplay.
min-players: 2

# Controls when (or if) the server re-locks after being unlocked:
#   BELOW_MIN - Start the grace period and re-lock when counted players drop below min-players.
#   EMPTY     - Stay unlocked until 0 counted players remain online (ignores grace-period-seconds).
#   NEVER     - Stay permanently unlocked for the rest of the server session once unlocked.
relock-mode: "BELOW_MIN"

# Seconds to wait before re-locking when the player count drops below min-players (BELOW_MIN mode).
# Set to 0 to re-lock immediately without a grace period.
grace-period-seconds: 60

# Whether players with the 'waitforme.bypass' permission count toward min-players.
count-bypassed-players: true

# Pause daylight cycle, weather cycle, random tick speed, and natural mob spawning while locked.
# Original gamerule values are saved and restored automatically on unlock and server shutdown.
world-freeze: true

# Optional dynamic server list MOTD shown while the server is locked.
motd:
  enabled: false
  locked-motd: "<gold><bold>WaitForMe</bold></gold> <gray>- Waiting for players (<yellow>{current}/{required}</yellow>)</gray>\n<gray>Currently waiting:</gray> <aqua>{players}</aqua>"

# Sound played to all players when the server unlocks.
unlock-sound:
  enabled: true
  sound: "entity.player.levelup"
  volume: 1.0
  pitch: 1.0

# Optional Discord webhook notifications (sent asynchronously).
discord-webhook:
  enabled: false
  url: ""
  player-waiting: "**{player}** is waiting to play! ({current}/{required})"
  server-unlocked: "Server unlocked! ({current}/{required})"

messages:
  dialog:
    title: "<gold><bold>Waiting for Players</bold></gold>"
    body: "<white>Waiting for players (<yellow>{current}</yellow>/<yellow>{required}</yellow>)...</white>\n<gray>Currently waiting:</gray> <aqua>{players}</aqua>\n\n<gray>Gameplay will unlock automatically once enough players join.</gray>"
    locked-title: "<red><bold>Server Locked</bold></red>"
    locked-body: "<white>The server has been manually locked by an administrator.</white>\n<gray>Please wait until it is unlocked.</gray>"
    empty-players: "None"
    disconnect-button: "<red>Disconnect</red>"
    disconnect-reason: "<yellow>Disconnected while waiting for players ({current}/{required}).</yellow>"

  unlock:
    chat: "<green><bold>Server Unlocked!</bold></green> <gray>Enough players are online (<white>{current}/{required}</white>). Have fun!</gray>"
    title: "<green><bold>Server Unlocked!</bold></green>"
    subtitle: "<gray><white>{current}/{required}</white> players online</gray>"

  grace-period:
    start: "<yellow><bold>Warning!</bold></yellow> <gray>Player count dropped below <white>{required}</white> (<white>{current}/{required}</white>). Locking in <gold>{seconds}s</gold>!</gray>"
    bossbar: "<yellow>Server locking in <gold><bold>{seconds}s</bold></gold></yellow> <gray>(<white>{current}/{required}</white>)</gray>"
    cancelled: "<green>Lock cancelled!</green> <gray>Enough players are online again (<white>{current}/{required}</white>).</gray>"
    expired: "<red>Grace period ended.</red> <gray>Waiting for players (<white>{current}/{required}</white>)...</gray>"

  commands:
    no-permission: "<red>You do not have permission to use this command.</red>"
    usage: "<yellow>Usage:</yellow> <white>/waitforme status</white> <gray>|</gray> <white>reload</white> <gray>|</gray> <white>modes</white>"
    modes-usage: "<yellow>Usage:</yellow> <white>/waitforme modes \\<auto|lock|unlock></white>"
    reloaded: "<green>WaitForMe configuration reloaded.</green> <gray>State:</gray> {state} <gray>(<white>{current}/{required}</white>)</gray>"
    force-unlocked: "<green>Server force-unlocked.</green> <gray>State:</gray> {state} <gray>(<white>{current}/{required}</white>)</gray>"
    already-unlocked: "<yellow>Server is already force-unlocked.</yellow> <gray>(<white>{current}/{required}</white>)</gray>"
    force-locked: "<red>Server force-locked.</red> <gray>State:</gray> {state} <gray>(<white>{current}/{required}</white>)</gray>"
    already-locked: "<yellow>Server is already force-locked.</yellow> <gray>(<white>{current}/{required}</white>)</gray>"
    auto-mode: "<aqua>Returned to automatic mode.</aqua> <gray>State:</gray> {state} <gray>(<white>{current}/{required}</white>)</gray>"
    already-auto: "<yellow>Server is already in automatic mode.</yellow> <gray>State:</gray> {state} <gray>(<white>{current}/{required}</white>)</gray>"
    status: "<gold><bold>WaitForMe Status</bold></gold>\n<gray>State:</gray> {state}\n<gray>Players:</gray> <white>{current}/{required}</white>\n<gray>Relock mode:</gray> <aqua>{relock_mode}</aqua>"
    status-grace-extra: "\n<gray>Grace period remaining:</gray> <yellow>{seconds}s</yellow>"
    states:
      locked: "<red><bold>LOCKED</bold></red>"
      unlocked: "<green><bold>UNLOCKED</bold></green>"
      grace-period: "<yellow><bold>GRACE PERIOD</bold></yellow>"
      forced-suffix: " <gray>(Forced)</gray>"
```

### Message Reference

Every configurable message key in `config.yml`, where and when it appears, and which `{placeholder}` tokens it supports:

| Config Key | When It's Used | Supported Placeholders |
| :--- | :--- | :--- |
| `motd.locked-motd` | Shown as the server list MOTD while the server is locked (when `motd.enabled` is `true`). | `{current}`, `{required}`, `{players}` |
| `discord-webhook.player-waiting` | Sent to Discord when a player joins and enters the waiting queue (when `discord-webhook.enabled` is `true`). | `{player}`, `{current}`, `{required}`, `{players}` |
| `discord-webhook.server-unlocked` | Sent to Discord when the server unlocks (automatically or via `/waitforme modes unlock`). | `{current}`, `{required}`, `{players}` |
| `messages.dialog.title` | Title at the top of the waiting screen while waiting for `min-players` in `AUTO` mode. | `{current}`, `{required}`, `{players}`, `{relock_mode}` |
| `messages.dialog.body` | Main message on the waiting screen while below `min-players` in `AUTO` mode. | `{current}`, `{required}`, `{players}`, `{relock_mode}` |
| `messages.dialog.locked-title` | Title at the top of the waiting screen when manually locked via `/waitforme modes lock`. | `{current}`, `{required}`, `{players}`, `{relock_mode}` |
| `messages.dialog.locked-body` | Main message on the waiting screen when manually locked via `/waitforme modes lock`. | `{current}`, `{required}`, `{players}`, `{relock_mode}` |
| `messages.dialog.empty-players` | Fallback text shown for `{players}` (and `%waitforme_players%`) when nobody is waiting. | None |
| `messages.dialog.disconnect-button` | Label on the Disconnect button beneath the waiting screen text. | `{current}`, `{required}`, `{players}`, `{relock_mode}` |
| `messages.dialog.disconnect-reason` | Shown on the player's disconnect screen after clicking the Disconnect button. | `{current}`, `{required}`, `{players}`, `{relock_mode}` |
| `messages.unlock.chat` | Broadcast in chat to all players when the server unlocks. | `{current}`, `{required}`, `{players}`, `{relock_mode}` |
| `messages.unlock.title` | Large on-screen title shown to all players when the server unlocks. | `{current}`, `{required}`, `{players}`, `{relock_mode}` |
| `messages.unlock.subtitle` | Smaller subtitle shown beneath `messages.unlock.title` when the server unlocks. | `{current}`, `{required}`, `{players}`, `{relock_mode}` |
| `messages.grace-period.start` | Chat warning sent to non-bypassed online players when the grace period countdown starts (`BELOW_MIN` mode). | `{current}`, `{required}`, `{seconds}`, `{players}`, `{relock_mode}` |
| `messages.grace-period.bossbar` | Text shown on the BossBar during the grace period countdown (updated every second). | `{current}`, `{required}`, `{seconds}`, `{players}`, `{relock_mode}` |
| `messages.grace-period.cancelled` | Chat message sent to online players if enough players rejoin before the grace timer reaches zero. | `{current}`, `{required}`, `{players}`, `{relock_mode}` |
| `messages.grace-period.expired` | Chat message sent to non-bypassed online players when the grace timer hits zero and the server re-locks. | `{current}`, `{required}`, `{players}`, `{relock_mode}` |
| `messages.commands.no-permission` | Sent when someone without `waitforme.admin` runs an admin subcommand. | `{current}`, `{required}`, `{seconds}`, `{players}`, `{state}`, `{relock_mode}` |
| `messages.commands.usage` | Sent when `/waitforme` is run with no arguments or an unknown subcommand. | `{current}`, `{required}`, `{seconds}`, `{players}`, `{state}`, `{relock_mode}` |
| `messages.commands.modes-usage` | Sent when `/waitforme modes` is run with no mode or an invalid mode name. | `{current}`, `{required}`, `{seconds}`, `{players}`, `{state}`, `{relock_mode}` |
| `messages.commands.reloaded` | Confirmation sent after `/waitforme reload` finishes reloading and re-evaluating state. | `{current}`, `{required}`, `{seconds}`, `{players}`, `{state}`, `{relock_mode}` |
| `messages.commands.force-unlocked` | Confirmation sent when `/waitforme modes unlock` activates force-unlock. | `{current}`, `{required}`, `{seconds}`, `{players}`, `{state}`, `{relock_mode}` |
| `messages.commands.already-unlocked` | Sent when `/waitforme modes unlock` is run while already force-unlocked. | `{current}`, `{required}`, `{seconds}`, `{players}`, `{state}`, `{relock_mode}` |
| `messages.commands.force-locked` | Confirmation sent when `/waitforme modes lock` activates force-lock. | `{current}`, `{required}`, `{seconds}`, `{players}`, `{state}`, `{relock_mode}` |
| `messages.commands.already-locked` | Sent when `/waitforme modes lock` is run while already force-locked. | `{current}`, `{required}`, `{seconds}`, `{players}`, `{state}`, `{relock_mode}` |
| `messages.commands.auto-mode` | Confirmation sent when `/waitforme modes auto` clears a manual override. | `{current}`, `{required}`, `{seconds}`, `{players}`, `{state}`, `{relock_mode}` |
| `messages.commands.already-auto` | Sent when `/waitforme modes auto` is run while already in automatic mode. | `{current}`, `{required}`, `{seconds}`, `{players}`, `{state}`, `{relock_mode}` |
| `messages.commands.status` | Output displayed when running `/waitforme status`. | `{current}`, `{required}`, `{seconds}`, `{players}`, `{state}`, `{relock_mode}` |
| `messages.commands.status-grace-extra` | Extra line appended to `/waitforme status` while a grace period countdown is active. | `{current}`, `{required}`, `{seconds}`, `{players}`, `{state}`, `{relock_mode}` |
| `messages.commands.states.locked` | Styled label inserted for `{state}` when the server is locked. | None |
| `messages.commands.states.unlocked` | Styled label inserted for `{state}` when the server is unlocked. | None |
| `messages.commands.states.grace-period` | Styled label inserted for `{state}` during the grace period countdown. | None |
| `messages.commands.states.forced-suffix` | Suffix appended to `{state}` when a manual `/waitforme modes lock` or `unlock` override is active. | None |

---

## Metrics (bStats)

WaitForMe uses [bStats](https://bstats.org/plugin/bukkit/WaitForMe/35739) (Plugin ID `35739`) to collect anonymous usage statistics, including a custom chart for the active `relock-mode`. You can opt out at any time in `plugins/bStats/config.yml`.

---

## Building from Source

Compiles Java **21** bytecode targeting Paper **1.21.7 – 26.3+** (uses a Java 25 toolchain by default for `runServer` on Paper 26.3).

```bash
# Clone the repository
git clone https://github.com/g0ofert/WaitForMe.git
cd WaitForMe

# Build the shaded plugin JAR (Linux / macOS)
./gradlew shadowJar build

# Build the shaded plugin JAR (Windows)
.\gradlew.bat shadowJar build
```

The compiled, shaded plugin JAR will be output to `build/libs/WaitForMe-<version>.jar`.

To test locally with a managed Paper 26.3 test server via `run-paper`:

```bash
./gradlew runServer
```
