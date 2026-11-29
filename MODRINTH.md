**Stop friends from sneaking onto the SMP and beating the Ender Dragon alone.**

**WaitForMe** keeps your shared survival server paused until enough players are online to play together. Instead of awkward lobby hacks or kicking solo players, waiting players see a clean, built-in Minecraft waiting screen—working on **100% vanilla clients** with no mods or resource packs required.

---

## How It Works

1. **Joining While Locked:** When you join the server and fewer than the required number of players are ready, Minecraft shows a clean waiting screen with a live player count (`1/2`), a list of who is waiting, and a **Disconnect** button—without loading you into danger.
2. **Unlocking Together:** The moment enough friends join to meet your player limit, the waiting screen closes automatically, everyone spawns into the world together, an unlock announcement and sound play, and the world resumes right where you left off.
3. **When Someone Leaves:** If a player disconnects and drops the server below the limit, WaitForMe doesn't freeze you mid-jump—a BossBar countdown gives everyone time to get somewhere safe before returning to the waiting screen (or you can choose to stay unlocked until the server empties or for the rest of the session).

---

## Key Features

- **Clean Native Waiting Screen** — Uses Minecraft's built-in menu screen to show the live `{current}/{required}` player count and who is currently waiting (`{players}`), with a one-click **Disconnect** button and zero client mods needed.
- **Flexible Re-Lock Modes** — Pick how strict you want your server to be:
  - `BELOW_MIN` *(Default)* — Starts the countdown and re-locks whenever online players drop below your minimum.
  - `EMPTY` — Stays unlocked once a session starts, even if friends log off early; only re-locks once everyone has left.
  - `NEVER` — Unlocks once and stays open for the rest of the server session until the next restart.
- **Grace Period Countdown** — Gives remaining players a customizable warning timer (default `60s`) with a BossBar so nobody gets locked mid-combat or over lava. If enough friends rejoin before the timer hits zero, the lock cancels automatically.
- **World Freeze While Locked** — Automatically pauses daylight, weather, crop/random ticks, and natural mob spawning while waiting, then restores your exact world gamerules when the server unlocks or shuts down.
- **Optional Discord Webhook Alerts** — Ping a Discord channel when a friend hops on and is waiting to play, or when enough people are online and the server unlocks.
- **Dynamic Server List MOTD & Unlock Sound** — Optionally show who is waiting right on your multiplayer server list MOTD while locked, and play a celebratory sound when gameplay unlocks.
- **Admin Controls & Bypass** — Force lock (`/waitforme modes lock`), force unlock (`/waitforme modes unlock`), or return to automatic mode (`/waitforme modes auto`) anytime—with a dedicated manual-lock waiting message—or grant `waitforme.bypass` to exempt staff/spectators.
- **PlaceholderAPI Support** — Optionally display live WaitForMe counts, state, and waiting player names on scoreboards, tab lists, or holograms.

---

## Quick Installation

**Requirements:** Paper **1.21.7 – 26.3+** and Java **21+**

1. Download the latest `WaitForMe` `.jar` from the **Versions** tab.
2. Drop it into your server's `plugins/` folder and start or restart your server.
3. Open `plugins/WaitForMe/config.yml` to adjust `min-players`, `relock-mode`, messages, or optional extras, then run `/waitforme reload` to apply your changes immediately.

---

## Commands & Permissions

### Commands

| Command | Alias | What It Does | Permission |
| :--- | :--- | :--- | :--- |
| `/waitforme status` | `/wfm status` | Shows the current lock state (including `(Forced)` when overridden), player count, and active re-lock mode. | Everyone |
| `/waitforme reload` | `/wfm reload` | Reloads `config.yml` and immediately updates the server lock state. | `waitforme.admin` |
| `/waitforme modes auto` | `/wfm modes auto` | Resets any manual lock or unlock override back to automatic mode and immediately re-checks the lock state. | `waitforme.admin` |
| `/waitforme modes lock` | `/wfm modes lock` | Immediately locks the server, shows the manual-lock waiting screen, and keeps it locked regardless of player count until reset with `/waitforme modes auto`. | `waitforme.admin` |
| `/waitforme modes unlock` | `/wfm modes unlock` | Immediately unlocks the server, releases anyone waiting, cancels any countdown, and keeps it unlocked until reset with `/waitforme modes auto`. | `waitforme.admin` |

### Permissions

| Permission | Default | What It Grants |
| :--- | :--- | :--- |
| `waitforme.admin` | Operators (`op`) | Access to `/waitforme reload` and `/waitforme modes <auto|lock|unlock>`. |
| `waitforme.bypass` | Nobody (`false`) | Lets a player join and play normally without being locked or shown the waiting screen. |

> **Tip:** `waitforme.bypass` is off by default—even for server ops—so server owners get the same multiplayer experience as their friends unless they explicitly grant it. **LuckPerms is completely optional**: WaitForMe works out of the box with Paper's built-in OP/permission system, and automatically hooks into LuckPerms if installed for fine-grained `waitforme.bypass` control.

---

## Configuration & Placeholders

All messages support [MiniMessage](https://docs.advntr.dev/minimessage/format.html) colors and styling (like `<gold>`, `<bold>`, `<green>`) alongside simple `{placeholder}` tokens.

<details>
<summary>Click to view default config.yml</summary>

```yaml
# WaitForMe Configuration
# All text values support Adventure MiniMessage formatting:
# https://docs.advntr.dev/minimessage/format.html
#
# Available placeholders (where applicable):
#   {current}     - Current counted online + waiting players
#   {required}    - Minimum players required to unlock
#   {seconds}     - Seconds remaining in the grace period
#   {players}     - Comma-separated list of waiting player usernames
#   {player}      - Joining player username (Discord webhook player-waiting message)
#   {state}       - Current server lock state (commands only)
#   {relock_mode} - Active relock-mode setting (commands only)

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

</details>

### Message Reference

Not sure what a message in `config.yml` controls? Here's when every configurable text value appears and which `{placeholder}` tokens you can use in it:

| Config Key | When It's Used | Supported Placeholders |
| :--- | :--- | :--- |
| `motd.locked-motd` | Shown as the server list MOTD while the server is locked (when `motd.enabled` is `true`). | `{current}`, `{required}`, `{players}` |
| `discord-webhook.player-waiting` | Sent to Discord when a player joins and enters the waiting screen (when `discord-webhook.enabled` is `true`). | `{player}`, `{current}`, `{required}`, `{players}` |
| `discord-webhook.server-unlocked` | Sent to Discord when the server unlocks (automatically or via `/waitforme modes unlock`). | `{current}`, `{required}`, `{players}` |
| `messages.dialog.title` | Title at the top of the waiting screen while waiting for `min-players`. | `{current}`, `{required}`, `{players}`, `{relock_mode}` |
| `messages.dialog.body` | Main message shown on the waiting screen while below `min-players`. | `{current}`, `{required}`, `{players}`, `{relock_mode}` |
| `messages.dialog.locked-title` | Title at the top of the waiting screen when manually locked via `/waitforme modes lock`. | `{current}`, `{required}`, `{players}`, `{relock_mode}` |
| `messages.dialog.locked-body` | Main message shown on the waiting screen when manually locked via `/waitforme modes lock`. | `{current}`, `{required}`, `{players}`, `{relock_mode}` |
| `messages.dialog.empty-players` | Fallback text shown for `{players}` (and `%waitforme_players%`) when nobody is waiting. | None |
| `messages.dialog.disconnect-button` | Label on the Disconnect button underneath the waiting screen text. | `{current}`, `{required}`, `{players}`, `{relock_mode}` |
| `messages.dialog.disconnect-reason` | Shown on the disconnect screen when a player clicks the Disconnect button. | `{current}`, `{required}`, `{players}`, `{relock_mode}` |
| `messages.unlock.chat` | Sent in chat to all players when the server unlocks. | `{current}`, `{required}`, `{players}`, `{relock_mode}` |
| `messages.unlock.title` | Big on-screen title shown to all players when the server unlocks. | `{current}`, `{required}`, `{players}`, `{relock_mode}` |
| `messages.unlock.subtitle` | Smaller subtitle displayed beneath the unlock title. | `{current}`, `{required}`, `{players}`, `{relock_mode}` |
| `messages.grace-period.start` | Chat warning sent to online players when the grace period countdown begins (`BELOW_MIN` mode). | `{current}`, `{required}`, `{seconds}`, `{players}`, `{relock_mode}` |
| `messages.grace-period.bossbar` | Text shown on the BossBar during the grace period countdown (updates every second). | `{current}`, `{required}`, `{seconds}`, `{players}`, `{relock_mode}` |
| `messages.grace-period.cancelled` | Chat message sent to online players if enough friends rejoin before the countdown ends. | `{current}`, `{required}`, `{players}`, `{relock_mode}` |
| `messages.grace-period.expired` | Chat message sent to online players right as the countdown hits zero and the server re-locks. | `{current}`, `{required}`, `{players}`, `{relock_mode}` |
| `messages.commands.no-permission` | Shown when a player without `waitforme.admin` tries to run an admin command. | `{current}`, `{required}`, `{seconds}`, `{players}`, `{state}`, `{relock_mode}` |
| `messages.commands.usage` | Shown when `/waitforme` is typed without arguments or with an unknown subcommand. | `{current}`, `{required}`, `{seconds}`, `{players}`, `{state}`, `{relock_mode}` |
| `messages.commands.modes-usage` | Shown when `/waitforme modes` is typed without a valid mode (`auto`, `lock`, or `unlock`). | `{current}`, `{required}`, `{seconds}`, `{players}`, `{state}`, `{relock_mode}` |
| `messages.commands.reloaded` | Confirmation shown after `/waitforme reload` applies your updated config. | `{current}`, `{required}`, `{seconds}`, `{players}`, `{state}`, `{relock_mode}` |
| `messages.commands.force-unlocked` | Confirmation shown when `/waitforme modes unlock` turns on force-unlock. | `{current}`, `{required}`, `{seconds}`, `{players}`, `{state}`, `{relock_mode}` |
| `messages.commands.already-unlocked` | Shown when `/waitforme modes unlock` is run while already force-unlocked. | `{current}`, `{required}`, `{seconds}`, `{players}`, `{state}`, `{relock_mode}` |
| `messages.commands.force-locked` | Confirmation shown when `/waitforme modes lock` turns on force-lock. | `{current}`, `{required}`, `{seconds}`, `{players}`, `{state}`, `{relock_mode}` |
| `messages.commands.already-locked` | Shown when `/waitforme modes lock` is run while already force-locked. | `{current}`, `{required}`, `{seconds}`, `{players}`, `{state}`, `{relock_mode}` |
| `messages.commands.auto-mode` | Confirmation shown when `/waitforme modes auto` clears a manual override. | `{current}`, `{required}`, `{seconds}`, `{players}`, `{state}`, `{relock_mode}` |
| `messages.commands.already-auto` | Shown when `/waitforme modes auto` is run while already in automatic mode. | `{current}`, `{required}`, `{seconds}`, `{players}`, `{state}`, `{relock_mode}` |
| `messages.commands.status` | Output shown when running `/waitforme status`. | `{current}`, `{required}`, `{seconds}`, `{players}`, `{state}`, `{relock_mode}` |
| `messages.commands.status-grace-extra` | Extra line appended to `/waitforme status` while a grace period countdown is running. | `{current}`, `{required}`, `{seconds}`, `{players}`, `{state}`, `{relock_mode}` |
| `messages.commands.states.locked` | Styled label inserted for `{state}` when the server is locked. | None |
| `messages.commands.states.unlocked` | Styled label inserted for `{state}` when the server is unlocked. | None |
| `messages.commands.states.grace-period` | Styled label inserted for `{state}` during the grace period countdown. | None |
| `messages.commands.states.forced-suffix` | Suffix added after `{state}` when a manual `/waitforme modes lock` or `unlock` override is active. | None |

### Config Placeholders

- `{current}` — Current counted players (online + waiting)
- `{required}` — Minimum players required to unlock
- `{seconds}` — Seconds remaining in the grace period countdown
- `{players}` — Comma-separated list of players currently waiting
- `{player}` — Username of the player who just started waiting *(Discord `player-waiting` message)*
- `{state}` — Current lock state *(command messages)*
- `{relock_mode}` — Active `relock-mode` setting *(command messages)*

### PlaceholderAPI Placeholders *(Optional)*

If your server has PlaceholderAPI installed, you can also use:

- `%waitforme_current%` — Current counted players
- `%waitforme_required%` — Minimum required players
- `%waitforme_state%` — Current state (`LOCKED`, `UNLOCKED`, or `GRACE_PERIOD`)
- `%waitforme_players%` — Comma-separated list of waiting players

---

*WaitForMe collects anonymous usage stats via [bStats](https://bstats.org/plugin/bukkit/WaitForMe/35739) to help guide updates — you can opt out anytime in `plugins/bStats/config.yml`.*
