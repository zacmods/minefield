# MineField (Bedrock)

**A mine-sweeping puzzle you play on foot.** Lay a board on the ground, then walk across it. Every tile you step on is revealed. Numbers tell you how many mines touch that tile. Plant flags on the tiles you think are mines. Clear every safe tile to win.

## Getting started

- **Craft a MineField Kit:** **TNT + Empty Map** anywhere in a crafting grid.
- **The guide:** the first time you have a kit, you also get the **MineField Guide**. Use it any time for the rules, the best times, shortcuts and the settings. Lost it? `/minefield:guide` gives you another.
- **Lay a board:** use the kit on the ground. The board stretches away from you in the direction you're facing.
- **Change difficulty:** sneak and use the kit.
- The kit isn't used up.

| Difficulty   | Size  | Mines |
|--------------|-------|-------|
| Beginner     | 9×9   | 10    |
| Intermediate | 16×16 | 40    |
| Expert       | 30×16 | 99    |

## Playing

- **Walk onto a covered (grass-green) tile** to reveal it. Your first step is always safe, and empty areas open up by themselves. Jumping over tiles is fine, but you reveal wherever you land.
- **Use any covered tile you can reach** (right-click, or tap on touch screens) to plant or remove a flag. Flags are solid posts, so nobody can wander onto one.
- **Use a revealed number** whose mines are all flagged to open the rest of its neighbours. A wrong flag will set off a mine!
- **During a game** the bar above your hotbar shows the difficulty, flags placed and the timer. The timer **pauses** when nobody is near the board.

**Winning and losing**

- **Lose:** the mine goes off. Every other mine is shown, and flags on safe tiles get a red X.
- **Win:** particles, a fanfare and a reward. Your time goes on the best-times list.
- **Afterwards:** a finished board clears itself after 60 seconds, and the original ground comes back.

**Leaving and coming back**

- Boards are saved with the world. Close it, come back, and every board is still there.
- A board nobody steps on clears itself after 10 minutes.
- A game nobody comes back to for 30 minutes clears itself.

**Best times:** kept per world, shared by everyone in it, with a top 10 for each difficulty. When several players solve a board together, the entry lists all their names.

**Multiplayer:** any number of players can work on the same board, and everyone who steps or flags gets the reward.

## Commands (no cheats needed)

| Command | What it does |
|---|---|
| `/minefield:start [beginner\|intermediate\|expert]` | Lay a board two blocks in front of you |
| `/minefield:start custom <width> <depth> <mines>` | A custom-size board (not ranked) |
| `/minefield:clear` | Remove the nearest board and put the ground back. Anyone can clear a finished game; during a game only the player who started it, or an operator |
| `/minefield:clear all` | Operators: remove every board. Run this before removing the add-on |
| `/minefield:scores [difficulty]` | Best times in chat |
| `/minefield:guide` | Get a MineField Guide |
| `/minefield:explosions [on\|off]` | Show or change whether mine blasts hurt players |
| `/minefield:settings` | Open the settings (operators) |
| `/minefield:help` | List the commands |

## Settings

Operators (in single player, that's you) can change these in the guide's **Settings** screen:

- Whether mine blasts hurt players (they never break blocks), and how strong they are
- How far away you can flag from
- When finished, untouched and abandoned boards clear themselves
- Whether only operators can start games
- The largest custom board
- Whether wrong flags get a red X
- Who gets the reward, and what each difficulty pays (any items)

## How the board fits into the world

- The board is always flat. The top layer of ground becomes tiles, and 3 blocks of air are cleared above it.
- Everything that was there is remembered and put back when the board goes. Players standing there are lifted out of the ground.
- Above the ground a board needs open space: grass, flowers and snow are fine, but not walls, trees or buildings.
- Boards won't go over chests, signs or other special blocks, unbreakable blocks, or too close to another board.
- No building over a board while it's in play.
- **Removing the add-on:** run `/minefield:clear all` first, or any board still in the world is left behind as unknown blocks.

## Requirements

- Minecraft Bedrock **26.60** or newer. No experimental toggles needed.
- Turn on **both** the behavior pack and the resource pack (importing the .mcaddon adds both).

By ZacMods. Also available for Java Edition (Fabric) on CurseForge.
