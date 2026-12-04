# Step Sweeper

Minesweeper you play on foot. A Fabric mod for **Minecraft Java 26.3**.

Lay a board on the ground, then walk across it. Every tile you step on is revealed. Numbers tell you how many mines touch that tile. Plant flags on the tiles you think are mines. Clear every safe tile to win.

## Playing

**Start a game**

- **Command:** `/stepsweeper start beginner` (also `intermediate` or `expert`). The board appears two blocks in front of you.
- **Custom size:** `/stepsweeper start custom <width> <depth> <mines>`
- **Minesweeper Kit:** craft it from **TNT + Empty Map** (shapeless). The recipe appears in your recipe book as soon as you pick up TNT or a map. It is also in the Tools & Utilities creative tab.
  - Right-click the ground to lay a board in front of you.
  - Sneak + right-click to switch between Beginner, Intermediate and Expert.

`/minesweeper` works as another name for `/stepsweeper`.

| Difficulty   | Size  | Mines |
|--------------|-------|-------|
| Beginner     | 9×9   | 10    |
| Intermediate | 16×16 | 40    |
| Expert       | 30×16 | 99    |

**On the board**

- **Walk onto a covered (grass-green) tile** to reveal it.
  - Your first step is always safe.
  - Empty areas open up automatically.
  - Jumping over tiles is fine, but you reveal wherever you land.
- **Right-click a covered tile next to you** to plant or remove a flag.
  - Flags are solid posts, so you can't wander onto one by accident.
- **Right-click a revealed number** whose mines are all flagged to open its remaining neighbours ("chording"). A wrong flag will set off a mine.
- **During a game,** the bar above your hotbar shows the difficulty, flags placed and the timer.

**Winning and losing**

- **Lose:** the mine goes off. Every other mine is shown, and flags on safe tiles get a red X.
- **Win:** you get particles, a fanfare and a reward. Your time goes on the best-times list.
- **Afterwards:** the board clears itself after 60 seconds and the original ground comes back.

**Other commands**

- `/stepsweeper clear`: removes the nearest board and puts the ground back.
  - Any player can clear a finished game.
  - During a game, only the player who started it or an operator can.
- `/stepsweeper scores [difficulty]`: best times, saved per world.
- `/stepsweeper reload`: re-reads the config. Operators only.
- `/stepsweeper help`

**Multiplayer:** any number of players can work on the same board. Everyone who steps or flags counts as a participant. They share the credit on the best-times list, and each of them gets the reward.

> The mod has to be installed on **both the server and every player's game**, because it adds new blocks. Fabric API is required.

## Settings (`config/stepsweeper.json`)

The file is created the first time the game starts. Edit it, then run `/stepsweeper reload`.

| Setting | Default | What it does |
|---|---|---|
| `mineMode` | `"explosion"` | `"explosion"` = a real blast that hurts and knocks back nearby players (it never breaks blocks). `"harmless"` = boom effects only. |
| `explosionPower` | `1.0` | Blast strength in explosion mode. TNT is 4.0. |
| `flagReach` | `1` | How many tiles away you can flag from. 1 = only the tiles touching yours. |
| `cleanupDelaySeconds` | `60` | Seconds after a game ends before the board clears. 0 = wait for `/stepsweeper clear`. |
| `startPermissionLevel` | `0` | Who may start games. 0 = everyone, 2 = operators only. |
| `maxCustomSize` | `40` | Largest side length for custom boards. |
| `showWrongFlags` | `true` | Mark wrong flags with a red X after a loss. |
| `rewardAllParticipants` | `true` | Reward everyone who played, or only the last player to join. |
| `rewards` | emeralds/diamonds | Items given on a win, per difficulty. Use any item id, e.g. `"minecraft:golden_apple"`. |

## How the board fits into the world

- The board is always flat.
- The top layer of ground is swapped for tiles, and 3 blocks of air are cleared above it.
- Everything that was there is remembered and put back when the board is removed. Players standing there are lifted out of the ground.
- Boards won't be placed over chests or other containers, unbreakable blocks, or too close to another board.
- When the server shuts down, all boards are removed and the ground is restored. Games in progress are lost.
- If the game crashes mid-game, leftover tiles can be broken by hand.

## Building the .jar with GitHub

1. Create a new repository on GitHub. Private is fine.
2. Upload everything in this folder, including the hidden `.github` folder:
   - **With git:** `git init`, `git add .`, `git commit -m "Step Sweeper"`, then push.
   - **On the website:** use *Add file → Upload files*, and drag the folder contents in. Make sure `.github/workflows/build.yml` comes along.
3. Open the **Actions** tab. The **build** workflow runs on every push. You can also start it by hand with *Run workflow*.
4. When it finishes with a green tick, open the run and download **Artifacts**. Inside is `stepsweeper-1.0.0.jar`, which is the mod. Ignore the `-sources` jar.
5. Put the jar and [Fabric API](https://modrinth.com/mod/fabric-api) in your `mods` folder, using the Fabric Loader for 26.3.

If the build fails, open the failed step and copy the red error lines. They point to the exact file and line to fix.

## Publishing on Modrinth

1. On modrinth.com, choose *Create a project* → *Mod*.
2. Upload `stepsweeper-1.0.0.jar` as the first version. Set these fields:
   - **Loader:** Fabric
   - **Game version:** 26.3
   - **Environment:** client and server
3. Add **Fabric API** as a required dependency.
4. `src/main/resources/assets/stepsweeper/icon.png` works as the project icon.

## Changing the look

All textures are 16×16 PNGs in `src/main/resources/assets/stepsweeper/textures/`. Edit them in any pixel editor. `tools/make_assets.py` is the script that generated them, if you'd rather tweak colours in code.
