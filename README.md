# ShadowFireCelebration (Paper 26.3, Java 25)

**Status: source only. It has not been compiled against Paper or run on a server.**
Test it on a copy of your server before the live one.

## Build in GitHub Codespaces
1. Create a GitHub repository and upload the contents of this folder (keep `.github`).
2. Code > Codespaces > Create codespace, then run:

       sdk install java 25-tem
       sdk install gradle
       gradle build

3. The jar is `build/libs/ShadowFireCelebration.jar`.

Without Codespaces: pushing to GitHub runs the **Build** action (Actions tab). Download the jar from the run's artifacts.
If the build fails, send the full error text back to be fixed.

## Install
Put the jar in `plugins/` and restart. Do not hot-load it.

## Setup (stand where each thing should be)
    /sfc setup stage            fireworks, countdown pillars, chickens
    /sfc setup arena1           gift arena corner (at ground level)
    /sfc setup arena2           opposite corner (200 x 200 max)
    /sfc setup gifts            place 60 gifts
    /sfc setup giftboard        live leaderboard
    /sfc setup tree
    /sfc setup monument
    /sfc setup run start
    /sfc setup run checkpoint   repeat, in order
    /sfc setup run finish

## Commands
| Command | Who |
|---|---|
| `/sfc help`, `/sfc stats`, `/sfc gifts` | players |
| `/sfc speedrun [join/leave/top]` | players |
| `/sfc tree submit <message>`, `/sfc tree read [page]` | players |
| `/sfc start [seconds]`, `/sfc end` | admin |
| `/sfc countdown [seconds/midnight/stop]` | admin |
| `/sfc chaos [lowgravity/speed/fireworkrain/disco/chickens/snow/random/stop]` | admin |
| `/sfc tree pending`, `approve <id>`, `deny <id>`, `remove <id>` | admin |
| `/sfc setup ...`, `/sfc reload`, `/sfc gifts reset confirm` | admin |

`/sfc` is short for `/sfcelebration`.

## Permissions
`sfc.use` (everyone) and `sfc.admin` (ops; includes `sfc.use`).

## Data
Settings: `config.yml`, `messages.yml`, `rewards.yml`, `events.yml`, `locations.yml`.
Progress: `playerdata/`. The last 10 startup backups are in `backups/`.
Existing files are never replaced by the defaults.

## Notes
- Monument, tree, gifts, pillars and holograms are display entities. They do not change your blocks and have no collision.
- Follower counts are entered by an admin (`/sfc setup followers 1950`); the plugin does not read Instagram.
- The champion tag uses a LuckPerms command in `rewards.yml`.
- Speedrun checks cover order, teleport, flight, gliding, vehicles and gamemode. It is not a full anti-cheat.

## Test checklist (none of these have been run)
Every command as a player and as op; collect a gift, rejoin, restart, confirm it stays collected;
finish and cheat a speedrun; run a countdown during a celebration and a mini-event; `/sfc reload`;
stop the server mid-event and check nothing is left behind.
