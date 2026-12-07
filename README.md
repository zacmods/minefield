# MineField

A mine-sweeping puzzle you play on foot. A Fabric mod for **Minecraft Java 26.3**.

Lay a board on the ground, then walk across it. Every tile you step on is revealed. Numbers tell you how many mines touch that tile. Plant flags on the tiles you think are mines. Clear every safe tile to win.

## Getting started

- **Craft a MineField Kit:** put **TNT + Empty Map** anywhere in a crafting grid.
  - The recipe appears in your recipe book as soon as you pick up TNT or a map.
  - The kit is also in the Tools & Utilities creative tab.
- **The guide:** the first time you get a kit, you also get the **MineField Guide**, an instruction manual with the rules.
  - Its best-times pages update every time you open it.
  - Its **Settings** page lets you switch mine blasts on or off.
  - Its last page has clickable shortcuts.
  - Lost it? `/minefield guide` gives you another.
- **Lay a board:** right-click the ground with the kit. The board stretches away from you in the direction you're facing.
- **Change difficulty:** sneak + right-click with the kit.
- The kit isn't used up.

| Difficulty   | Size  | Mines |
|--------------|-------|-------|
| Beginner     | 9×9   | 10    |
| Intermediate | 16×16 | 40    |
| Expert       | 30×16 | 99    |

## Playing

- **Walk onto a covered (grass-green) tile** to reveal it.
  - Your first step is always safe.
  - Empty areas open up automatically.
  - Jumping over tiles is fine, but you reveal wherever you land.
- **Right-click any covered tile you can reach** (about 4 blocks, like placing a block) to plant or remove a flag.
  - Flags are solid posts, so nobody can wander onto one.
- **Right-click a revealed number** whose mines are all flagged to open its remaining neighbours ("chording"). A wrong flag will set off a mine.
- **During a game,** the bar above your hotbar shows the difficulty, flags placed and the timer.
  - The timer **pauses** when nobody is near the board.

**Winning and losing**

- **Lose:** the mine goes off. Every other mine is shown, and flags on safe tiles get a red X.
- **Win:** you get particles, a fanfare and a reward. Your time goes on the best-times list.
- **Afterwards:** a finished board clears itself after 60 seconds, and the original ground comes back.

**Leaving and coming back**

- **Boards are saved with the world.** Close the world or restart the server, and every board is still there, in the same state, when you return.
- **Untouched boards:** a board nobody has stepped on clears itself after 10 minutes.
- **Games in progress:** if nobody comes within 16 blocks of the board for 30 minutes, it clears itself. Or remove it with `/minefield clear`.

**Best times**

- Kept per world and shared by everyone in it, with a top 10 for each difficulty.
- When several players solve a board together, the entry lists all their names.
- Custom-size boards aren't ranked.

**Multiplayer:** any number of players can work on the same board. Everyone who steps or flags counts as a participant, and each of them gets the reward.

> The mod has to be installed on **both the server and every player's game**, because it adds new blocks. Fabric API is required.

## Commands

| Command | What it does |
|---|---|
| `/minefield start [beginner\|intermediate\|expert]` | Lay a board two blocks in front of you. |
| `/minefield start custom <width> <depth> <mines>` | Lay a custom-size board. |
| `/minefield clear` | Remove the nearest board and put the ground back. Any player can clear a finished game. During a game, only the player who started it or an operator can. |
| `/minefield clear all` | Operators only: remove every board in the world and put all the ground back. Run this before removing the mod. |
| `/minefield scores [difficulty]` | Best times in chat. |
| `/minefield guide` | Get a MineField Guide book. |
| `/minefield explosions [on\|off]` | Show or change whether mine blasts hurt players. Changing it works for the world's owner in single player or LAN (no cheats needed) and for server operators. |
| `/minefield reload` | Re-read the config. Operators only. |
| `/minefield help` | List these commands. |

## Settings (`config/minefield.json`)

The file is created the first time the game starts. Edit it, then run `/minefield reload`.

| Setting | Default | What it does |
|---|---|---|
| `mineMode` | `"explosion"` | `"explosion"` = a real blast that hurts and knocks back nearby players (it never breaks blocks). `"harmless"` = boom effects only. Also changeable from the guide's Settings page or `/minefield explosions on\|off`. |
| `explosionPower` | `1.0` | Blast strength in explosion mode. TNT is 4.0. |
| `flagReach` | `0` | How many tiles away you can flag from. 0 = any tile you can reach (about 4 blocks). 1 = only the tiles touching yours. |
| `cleanupDelaySeconds` | `60` | Seconds after a game ends before the board clears. 0 = wait for `/minefield clear`. |
| `untouchedBoardMinutes` | `10` | Minutes before a board nobody has stepped on clears itself. 0 = never. |
| `abandonedGameMinutes` | `30` | Minutes a game in progress can be left with nobody near it before it clears itself. 0 = never. |
| `startPermissionLevel` | `0` | Who may start games. 0 = everyone, 2 = operators only. |
| `maxCustomSize` | `40` | Largest side length for custom boards. |
| `showWrongFlags` | `true` | Mark wrong flags with a red X after a loss. |
| `rewardAllParticipants` | `true` | Reward everyone who played, or only the last player to join. |
| `rewards` | emeralds/diamonds | Items given on a win, per difficulty. Use any item id, e.g. `"minecraft:golden_apple"`. |

## How the board fits into the world

- The board is always flat.
- The top layer of ground is swapped for tiles, and 3 blocks of air are cleared above it.
- Everything that was there is remembered and put back when the board is removed. Players standing there are lifted out of the ground.
- Above the ground a board needs open space: grass, flowers and snow are fine, but not walls, trees or anything built. So a board can't be laid through a building.
- Boards won't be placed over chests or other containers, unbreakable blocks, or too close to another board.
- Board data is saved in the world folder as `minefield_boards.json`, and best times as `minefield_scores.json`.
- Anything that ends up on a board some other way while it's in play (pistons, falling sand, dispensers) drops as items when the board clears, instead of being lost.
- **Removing the mod:** run `/minefield clear all` first. Without the mod nothing can put the ground back, so any board still in the world leaves a hole.

## Building the .jar

GitHub builds the mod automatically on every push. To get the file:

1. Open the **Actions** tab and click the newest run with a green tick.
2. Download **Artifacts**.
3. Inside is `minefield-1.0.0+26.3.jar`. Ignore the `-sources` jar.
4. Put the jar in your `mods` folder with [Fabric API](https://www.curseforge.com/minecraft/mc-mods/fabric-api), using the Fabric Loader for 26.3.

## Download

MineField is published on CurseForge by **ZacMods**.

## Bedrock Edition

The `bedrock/` folder makes the Bedrock add-on (`MineField.mcaddon`, Bedrock 26.60+, no experiments). GitHub builds it on every push: download **minefield-mcaddon** from the run's *Artifacts*. To build it yourself: `python3 bedrock/build_packs.py . build/bedrock`. Store text: `bedrock/CURSEFORGE.md`.

| Path | What it is |
|---|---|
| `bedrock/build_packs.py` | Builds both packs and the .mcaddon. Reuses this repo's textures, icon and the 3D flag model |
| `bedrock/scripts/board.js` | The puzzle rules (a port of `Board.java`) |
| `bedrock/scripts/main.js` | Boards in the world, stepping, flags, saving, clean-up, best times, rewards, guide, settings, commands |
| `bedrock/tests/` | 30 checks: the rules, plus whole games played against a mock of the game: `node bedrock/tests/test.mjs` |

Differences from Java, because Bedrock add-ons work differently:
- Commands are namespaced: `/minefield:start expert`, `/minefield:clear`, `/minefield:scores`, `/minefield:guide`, `/minefield:explosions off`, `/minefield:settings`, `/minefield:help`.
- Settings live in the world (not a config file) and are changed in the guide's **Settings** screen or with `/minefield:settings`, by operators. In single player the world's owner is an operator.
- The guide opens as menu screens instead of a written book, so best times are always current.
- Boards and best times are saved inside the world itself.

## Changing the look

All textures are 16×16 PNGs in `src/main/resources/assets/minefield/textures/`. Edit them in any pixel editor. `tools/make_assets.py` is the script that generated them, if you'd rather tweak colours in code.
