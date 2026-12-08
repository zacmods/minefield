// MineField for Bedrock, by ZacMods: a mine-sweeping puzzle you play on foot.
//
// board.js holds the puzzle rules. This file connects them to the world: laying boards, stepping,
// flags, saving with the world, clean-up, best times, rewards, the guide, settings and commands.

import {
  world,
  system,
  ItemStack,
  Player,
  BlockPermutation,
  GameMode,
  PlayerPermissionLevel,
  CommandPermissionLevel,
  CustomCommandStatus,
  CustomCommandParamType,
} from "@minecraft/server";
import { ActionFormData, ModalFormData, FormCancelationReason } from "@minecraft/server-ui";
import * as B from "./board.js";

const NS = "minefield";
const TILE = `${NS}:tile`;
const KIT = `${NS}:kit`;
const GUIDE = `${NS}:guide`;
const TILE_STATE = `${NS}:tile`;
/** The tiles' block component (named apart from the block and its state). */
const TILE_CLICK = `${NS}:tile_click`;
/** Air cleared above the tiles, so the board is walkable. */
const HEADROOM = 3;

const DIFFICULTIES = {
  beginner: { name: "Beginner", width: 9, depth: 9, mines: 10 },
  intermediate: { name: "Intermediate", width: 16, depth: 16, mines: 40 },
  expert: { name: "Expert", width: 30, depth: 16, mines: 99 },
};
const PRESETS = ["beginner", "intermediate", "expert"];

// ------------------------------------------------------------------ settings

const DEFAULT_SETTINGS = {
  mineMode: "explosion", // "explosion" hurts and knocks back (never breaks blocks), "harmless" is effects only
  explosionPower: 1.0,
  flagReach: 0, // 0 = any tile you can reach, 1 = only the tiles touching yours, ...
  cleanupDelaySeconds: 60,
  untouchedBoardMinutes: 10,
  abandonedGameMinutes: 30,
  startPermission: "everyone", // or "operators"
  maxCustomSize: 40,
  showWrongFlags: true,
  rewardAllParticipants: true,
  rewards: {
    beginner: [["minecraft:emerald", 2]],
    intermediate: [["minecraft:diamond", 2], ["minecraft:emerald", 4]],
    expert: [["minecraft:diamond", 6], ["minecraft:emerald", 12]],
    custom: [["minecraft:emerald", 1]],
  },
};

let settingsCache;

/** A deep copy of plain data. (Minecraft's script engine has no structuredClone.) */
function copyOf(value) {
  return JSON.parse(JSON.stringify(value));
}

function settings() {
  if (!settingsCache) {
    const saved = parseJson(world.getDynamicProperty(`${NS}:settings`), {});
    settingsCache = { ...copyOf(DEFAULT_SETTINGS), ...saved };
    settingsCache.rewards = { ...copyOf(DEFAULT_SETTINGS.rewards), ...(saved.rewards ?? {}) };
  }
  return settingsCache;
}

function saveSettings(next) {
  settingsCache = next;
  world.setDynamicProperty(`${NS}:settings`, JSON.stringify(next));
}

// ------------------------------------------------------------------ small helpers

function parseJson(text, fallback) {
  if (typeof text !== "string") return fallback;
  try {
    return JSON.parse(text);
  } catch {
    return fallback;
  }
}

function formatTime(seconds) {
  let whole = Math.floor(seconds);
  let tenths = Math.round((seconds - whole) * 10);
  if (tenths === 10) {
    whole++;
    tenths = 0;
  }
  return `${Math.floor(whole / 60)}:${String(whole % 60).padStart(2, "0")}.${tenths}`;
}

function prettyId(id) {
  const short = id.split(":")[1] ?? id;
  return short.split("_").map((w) => w.charAt(0).toUpperCase() + w.slice(1)).join(" ");
}

function isOp(player) {
  try {
    return player.playerPermissionLevel === PlayerPermissionLevel.Operator;
  } catch {
    return false;
  }
}

function canStart(player) {
  return settings().startPermission !== "operators" || isOp(player);
}

/** In Bedrock the world's owner is an operator in single player and LAN games, so this covers them too. */
function canChangeSettings(player) {
  return isOp(player);
}

function isSpectator(player) {
  return player.getGameMode() === GameMode.Spectator;
}

function isAlive(player) {
  const health = player.getComponent("minecraft:health");
  return !health || health.currentValue > 0;
}

/** The ground block under a player's feet. */
function blockUnder(player) {
  const l = player.location;
  return { x: Math.floor(l.x), y: Math.floor(l.y - 0.05), z: Math.floor(l.z) };
}

/** The direction a player faces: "south" (+z), "west" (-x), "north" (-z) or "east" (+x). */
function facingOf(player) {
  const yaw = player.getRotation().y;
  const quarter = Math.round((((yaw % 360) + 360) % 360) / 90) % 4;
  return ["south", "west", "north", "east"][quarter];
}

const STEP = { south: [0, 1], west: [-1, 0], north: [0, -1], east: [1, 0] };

// ------------------------------------------------------------------ what a board may be laid over

// Blocks that hold extra data (text, items, patterns...) that couldn't be put back exactly.
const KEEPS_DATA = /chest|barrel|shulker_box|furnace|smoker|hopper|dispenser|dropper|crafter|sign|banner|(^|_)bed$|skull|_head$|flower_pot|lectern|bell$|beacon|enchanting_table|brewing_stand|cauldron|campfire|beehive|bee_nest|spawner|vault|decorated_pot|bookshelf|conduit|jukebox|noteblock|command_block|structure_block|jigsaw|end_gateway|end_portal|daylight_detector|comparator|piston|sculk_sensor|sculk_catalyst|sculk_shrieker|frame$|shelf|creaking_heart|suspicious_|copper_golem_statue|moving_block|lodestone|respawn_anchor|chalkboard/;

// Blocks nothing should remove.
const UNBREAKABLE = new Set([
  "minecraft:bedrock", "minecraft:barrier", "minecraft:end_portal_frame", "minecraft:end_portal", "minecraft:portal",
  "minecraft:end_gateway", "minecraft:light_block", "minecraft:allow", "minecraft:deny", "minecraft:border_block",
  "minecraft:reinforced_deepslate", "minecraft:structure_void", "minecraft:invisible_bedrock",
]);

// Above the ground a board needs open space. These can be cleared and put back.
const REPLACEABLE = new Set([
  "minecraft:short_grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern", "minecraft:deadbush",
  "minecraft:bush", "minecraft:short_dry_grass", "minecraft:tall_dry_grass", "minecraft:snow_layer", "minecraft:vine",
  "minecraft:glow_lichen", "minecraft:seagrass", "minecraft:fire", "minecraft:soul_fire", "minecraft:leaf_litter",
  "minecraft:pink_petals", "minecraft:wildflowers", "minecraft:firefly_bush", "minecraft:nether_sprouts",
  "minecraft:crimson_roots", "minecraft:warped_roots", "minecraft:brown_mushroom", "minecraft:red_mushroom",
  "minecraft:dandelion", "minecraft:poppy", "minecraft:blue_orchid", "minecraft:allium", "minecraft:azure_bluet",
  "minecraft:red_tulip", "minecraft:orange_tulip", "minecraft:white_tulip", "minecraft:pink_tulip",
  "minecraft:oxeye_daisy", "minecraft:cornflower", "minecraft:lily_of_the_valley", "minecraft:wither_rose",
  "minecraft:torchflower", "minecraft:sunflower", "minecraft:lilac", "minecraft:rose_bush", "minecraft:peony",
  "minecraft:closed_eyeblossom", "minecraft:open_eyeblossom", "minecraft:cactus_flower",
]);

function keepsData(block) {
  return KEEPS_DATA.test(block.typeId) || !!block.getComponent("minecraft:inventory");
}

function isReplaceable(block) {
  return block.isAir || block.isLiquid || REPLACEABLE.has(block.typeId) || block.hasTag("plant");
}

// ------------------------------------------------------------------ games

/**
 * One board in the world:
 *  id, dim, minX, y, minZ, difficulty ("beginner" ... or "custom"), creator (player id), board (Board),
 *  participants { playerId: name } in joining order, palette + runs (what was there before),
 *  createdMs, lastVisitedMs, endMs (-1 while playing), accumulatedMs + runningSince (the timer),
 *  cleanupWarned, clearing (waiting to put the ground back once the area is loaded)
 */
const games = [];
const dirty = new Set();

function maxX(g) {
  return g.minX + g.board.sizeX - 1;
}
function maxZ(g) {
  return g.minZ + g.board.sizeZ - 1;
}

function label(g) {
  if (g.difficulty === "custom") return `Custom ${g.board.sizeX}x${g.board.sizeZ}, ${g.board.mineCount} mines`;
  return DIFFICULTIES[g.difficulty].name;
}

/** Every position the board occupies (tiles plus headroom), always in the same order. */
function* volume(g) {
  for (let x = g.minX; x <= maxX(g); x++) {
    for (let z = g.minZ; z <= maxZ(g); z++) {
      for (let dy = 0; dy <= HEADROOM; dy++) yield { x, y: g.y + dy, z };
    }
  }
}

function isTile(g, dimId, p) {
  return g.dim === dimId && p.y === g.y && p.x >= g.minX && p.x <= maxX(g) && p.z >= g.minZ && p.z <= maxZ(g);
}

function isAboveBoard(g, dimId, p) {
  return g.dim === dimId && p.y > g.y && p.y <= g.y + HEADROOM
    && p.x >= g.minX && p.x <= maxX(g) && p.z >= g.minZ && p.z <= maxZ(g);
}

function isNear(g, dimId, l, margin) {
  return g.dim === dimId && l.x >= g.minX - margin && l.x <= maxX(g) + 1 + margin
    && l.z >= g.minZ - margin && l.z <= maxZ(g) + 1 + margin && l.y >= g.y - 8 && l.y <= g.y + 16;
}

function tileOwner(dimId, p) {
  return games.find((g) => !g.clearing && isTile(g, dimId, p));
}

function aboveOwner(dimId, p) {
  return games.find((g) => !g.clearing && isAboveBoard(g, dimId, p));
}

function nearest(player, maxDistance) {
  let best;
  let bestDist = maxDistance * maxDistance;
  const l = player.location;
  for (const g of games) {
    if (g.dim !== player.dimension.id) continue;
    const cx = Math.max(g.minX, Math.min(maxX(g) + 1, l.x));
    const cz = Math.max(g.minZ, Math.min(maxZ(g) + 1, l.z));
    const d = (l.x - cx) ** 2 + (l.z - cz) ** 2 + (l.y - g.y) ** 2;
    if (d <= bestDist) {
      bestDist = d;
      best = g;
    }
  }
  return best;
}

// Timer: it only runs while somebody is at the board.
function resumeTimer(g, now) {
  if (g.runningSince < 0) g.runningSince = now;
}
function pauseTimer(g, now) {
  if (g.runningSince >= 0) {
    g.accumulatedMs += now - g.runningSince;
    g.runningSince = -1;
  }
}
function elapsedSeconds(g) {
  let ms = g.accumulatedMs;
  if (g.runningSince >= 0) ms += Date.now() - g.runningSince;
  return ms / 1000;
}

function tilePermutation(value) {
  let v = value;
  if (v === B.WRONG_FLAG && !settings().showWrongFlags) v = B.FLAGGED;
  return BlockPermutation.resolve(TILE, { [TILE_STATE]: v });
}

// ------------------------------------------------------------------ saving with the world
// Each board is stored as JSON in world properties (split into pieces, since one property holds
// at most 32,767 characters). What was there before is a palette of block states plus run lengths.

const PIECE = 30000;

function writeBig(key, text) {
  const old = world.getDynamicProperty(`${key}#n`);
  const n = Math.max(1, Math.ceil(text.length / PIECE));
  for (let i = 0; i < n; i++) world.setDynamicProperty(`${key}#${i}`, text.slice(i * PIECE, (i + 1) * PIECE));
  if (typeof old === "number") for (let i = n; i < old; i++) world.setDynamicProperty(`${key}#${i}`, undefined);
  world.setDynamicProperty(`${key}#n`, n);
}

function readBig(key) {
  const n = world.getDynamicProperty(`${key}#n`);
  if (typeof n !== "number") return undefined;
  let text = "";
  for (let i = 0; i < n; i++) {
    const part = world.getDynamicProperty(`${key}#${i}`);
    if (typeof part !== "string") return undefined;
    text += part;
  }
  return text;
}

function deleteBig(key) {
  const n = world.getDynamicProperty(`${key}#n`);
  if (typeof n === "number") for (let i = 0; i < n; i++) world.setDynamicProperty(`${key}#${i}`, undefined);
  world.setDynamicProperty(`${key}#n`, undefined);
}

function saveGame(g) {
  const data = {
    id: g.id, dim: g.dim, minX: g.minX, y: g.y, minZ: g.minZ, difficulty: g.difficulty, creator: g.creator,
    participants: g.participants, board: g.board.save(), palette: g.palette, runs: g.runs,
    createdMs: g.createdMs, endMs: g.endMs, playedMs: Math.round(elapsedSeconds(g) * 1000),
    cleanupWarned: g.cleanupWarned, clearing: g.clearing,
  };
  writeBig(`${NS}:game:${g.id}`, JSON.stringify(data));
  dirty.delete(g.id);
}

function saveIndex() {
  world.setDynamicProperty(`${NS}:games`, JSON.stringify(games.map((g) => g.id)));
}

function saveAll() {
  for (const g of games) if (dirty.has(g.id)) saveGame(g);
}

function forget(g) {
  const i = games.indexOf(g);
  if (i >= 0) games.splice(i, 1);
  dirty.delete(g.id);
  deleteBig(`${NS}:game:${g.id}`);
  saveIndex();
}

let loaded = false;

/** Loads the boards that were in play last time, once, before anything else touches them. */
function ensureLoaded() {
  if (loaded) return;
  loaded = true;
  loadGames();
}

/** Loads the boards that were in play last time. Their timers start paused. */
function loadGames() {
  const ids = parseJson(world.getDynamicProperty(`${NS}:games`), []);
  const now = Date.now();
  for (const id of ids) {
    if (games.some((g) => g.id === id)) continue;
    const data = parseJson(readBig(`${NS}:game:${id}`), undefined);
    if (!data) {
      console.warn(`[MineField] board ${id} could not be read and was skipped`);
      continue;
    }
    try {
      games.push({
        ...data,
        board: B.Board.load(data.board),
        accumulatedMs: data.playedMs ?? 0,
        runningSince: -1,
        lastVisitedMs: now,
        redraw: true,
      });
    } catch (e) {
      console.warn(`[MineField] board ${id} is damaged: ${e}`);
    }
  }
  if (games.length) console.warn(`[MineField] loaded ${games.length} board(s)`);
}

/** Makes the tiles in the world match the saved game. Returns false while the area isn't loaded. */
function redraw(g) {
  const dim = world.getDimension(g.dim);
  for (let x = 0; x < g.board.sizeX; x++) {
    for (let z = 0; z < g.board.sizeZ; z++) {
      const block = dim.getBlock({ x: g.minX + x, y: g.y, z: g.minZ + z });
      if (!block) return false;
      const value = g.board.visualAt(x, z);
      const want = tilePermutation(value);
      /** @type {any} */
      const states = block.permutation.getAllStates();
      if (block.typeId !== TILE || states[TILE_STATE] !== want.getAllStates()[TILE_STATE]) {
        block.setPermutation(want);
      }
    }
  }
  return true;
}

function nextId() {
  const id = (world.getDynamicProperty(`${NS}:next_id`) ?? 1);
  world.setDynamicProperty(`${NS}:next_id`, Number(id) + 1);
  return Number(id);
}

// ------------------------------------------------------------------ laying a board

/**
 * Lays a board whose near edge starts at `start` (a ground block) and stretches away in `facing`.
 * Returns an error message, or undefined on success.
 */
function startGame(player, start, facing, difficulty, width, depth, mines) {
  ensureLoaded();
  const dim = player.dimension;
  const alongZ = facing === "south" || facing === "north";
  const sizeX = alongZ ? width : depth;
  const sizeZ = alongZ ? depth : width;
  let minX;
  let minZ;
  if (facing === "south") {
    minX = start.x - Math.floor(sizeX / 2);
    minZ = start.z;
  } else if (facing === "north") {
    minX = start.x - Math.floor(sizeX / 2);
    minZ = start.z - sizeZ + 1;
  } else if (facing === "east") {
    minX = start.x;
    minZ = start.z - Math.floor(sizeZ / 2);
  } else {
    minX = start.x - sizeX + 1;
    minZ = start.z - Math.floor(sizeZ / 2);
  }
  const y = start.y;
  const range = dim.heightRange;
  if (y < range.min || y + HEADROOM >= range.max) return "There's no room for a board at this height.";

  const probe = { dim: dim.id, minX, minZ, y, board: { sizeX, sizeZ } };
  for (const g of games) {
    if (g.dim === dim.id && minX <= maxX(g) + 2 && minX + sizeX - 1 >= g.minX - 2
        && minZ <= maxZ(g) + 2 && minZ + sizeZ - 1 >= g.minZ - 2) {
      return "That's too close to another MineField board.";
    }
  }

  // Make sure nothing valuable or unbreakable is in the way, and remember what's there.
  const palette = [];
  const paletteIndex = new Map();
  const cells = [];
  for (const p of volume(probe)) {
    const block = dim.getBlock(p);
    if (!block) return "Part of that area isn't loaded yet. Move closer and try again.";
    const at = `${p.x} ${p.y} ${p.z}`;
    if (block.typeId === TILE) return "There are leftover MineField tiles in the way.";
    if (keepsData(block)) return `There's a chest, sign or other special block in the way at ${at}.`;
    if (UNBREAKABLE.has(block.typeId)) return `There's an unbreakable block in the way at ${at}.`;
    if (p.y > y && !isReplaceable(block)) {
      return `Something is in the way above the ground at ${at}. A board needs open space (grass and flowers are fine).`;
    }
    const entry = { t: block.typeId, s: block.permutation.getAllStates() };
    if (block.isWaterlogged) entry.w = true;
    const key = JSON.stringify(entry);
    if (!paletteIndex.has(key)) {
      paletteIndex.set(key, palette.length);
      palette.push(entry);
    }
    cells.push(paletteIndex.get(key));
  }

  const g = {
    id: nextId(), dim: dim.id, minX, y, minZ, difficulty, creator: player.id,
    board: new B.Board(sizeX, sizeZ, mines), participants: {}, palette, runs: encodeRuns(cells),
    createdMs: Date.now(), lastVisitedMs: Date.now(), endMs: -1, accumulatedMs: 0, runningSince: -1,
    cleanupWarned: false, clearing: false,
  };
  const covered = tilePermutation(B.COVERED);
  const air = BlockPermutation.resolve("minecraft:air");
  for (const p of volume(g)) {
    const block = dim.getBlock(p);
    if (block.isWaterlogged) block.setWaterlogged(false);
    block.setPermutation(p.y === y ? covered : air);
  }
  games.push(g);
  saveGame(g);
  saveIndex();
  dim.playSound("beacon.activate", { x: start.x + 0.5, y: start.y + 1, z: start.z + 0.5 }, { volume: 0.8, pitch: 1.4 });
  message(g, `§aA ${label(g)} board is ready. Walk onto a tile to step on it. Use a nearby tile (right-click or tap) to plant or remove a flag.`);
  return undefined;
}

function encodeRuns(cells) {
  const out = [];
  for (let i = 0; i < cells.length;) {
    let j = i;
    while (j < cells.length && cells[j] === cells[i]) j++;
    out.push(`${cells[i]}x${j - i}`);
    i = j;
  }
  return out.join(",");
}

function decodeRuns(runs) {
  const cells = [];
  for (const part of runs.split(",")) {
    const [index, count] = part.split("x").map(Number);
    for (let k = 0; k < count; k++) cells.push(index);
  }
  return cells;
}

function permutationOf(entry) {
  try {
    return BlockPermutation.resolve(entry.t, entry.s);
  } catch {
    try {
      return BlockPermutation.resolve(entry.t);
    } catch {
      return BlockPermutation.resolve("minecraft:air");
    }
  }
}

// ------------------------------------------------------------------ clearing a board

/**
 * Puts the original ground back and lifts anyone who would end up inside it.
 * Returns false (and changes nothing) while part of the board isn't loaded.
 */
function restore(g) {
  const dim = world.getDimension(g.dim);
  const positions = [...volume(g)];
  for (const p of positions) if (!dim.getBlock(p)) return false;
  const saved = decodeRuns(g.runs).map((i) => g.palette[i]);

  // Anything that got onto the board some other way (pistons, falling sand...) drops as items
  // first, top down. A block of the same kind as the one being put back is left alone.
  for (let i = Math.min(positions.length, saved.length) - 1; i >= 0; i--) {
    const p = positions[i];
    const block = dim.getBlock(p);
    if (!block.isAir && !block.isLiquid && block.typeId !== TILE && block.typeId !== saved[i].t && !UNBREAKABLE.has(block.typeId)) {
      dim.runCommand(`setblock ${p.x} ${p.y} ${p.z} air destroy`);
    }
  }
  for (let i = 0; i < positions.length && i < saved.length; i++) {
    const block = dim.getBlock(positions[i]);
    block.setPermutation(permutationOf(saved[i]));
    if (saved[i].w) block.setWaterlogged(true);
  }
  for (const player of dim.getPlayers()) {
    if (!isNear(g, dim.id, player.location, 0.5)) continue;
    const feet = { x: Math.floor(player.location.x), y: Math.floor(player.location.y), z: Math.floor(player.location.z) };
    let safeY = feet.y;
    const limit = dim.heightRange.max - 2;
    const free = (yy) => dim.getBlock({ x: feet.x, y: yy, z: feet.z })?.isAir;
    while (safeY < limit && !(free(safeY) && free(safeY + 1))) safeY++;
    if (safeY !== feet.y) player.teleport({ x: player.location.x, y: safeY, z: player.location.z });
  }
  return true;
}

/** Clears a board now if its area is loaded, or as soon as it is. */
function clearGame(g) {
  if (restore(g)) {
    forget(g);
    return true;
  }
  g.clearing = true;
  dirty.add(g.id);
  return false;
}

// ------------------------------------------------------------------ results

function join(g, player) {
  if (!(player.id in g.participants)) {
    g.participants[player.id] = player.name;
    dirty.add(g.id);
  }
}

function apply(g, r, actor) {
  if (B.nothingHappened(r)) return;
  dirty.add(g.id);
  const now = Date.now();
  if (g.board.status === B.PLAYING) resumeTimer(g, now);
  const dim = world.getDimension(g.dim);
  for (const [x, z] of r.changed) {
    dim.getBlock({ x: g.minX + x, y: g.y, z: g.minZ + z })?.setPermutation(tilePermutation(g.board.visualAt(x, z)));
  }
  if (r.hitMine) {
    lose(g, r, actor);
  } else if (r.won) {
    win(g);
  } else if (r.changed.length && g.board.status === B.PLAYING) {
    const [fx, fz] = r.changed[0];
    const flagOnly = r.changed.length === 1 && g.board.visualAt(fx, fz) <= B.FLAGGED;
    if (!flagOnly) {
      dim.playSound("note.hat", { x: g.minX + fx + 0.5, y: g.y + 1, z: g.minZ + fz + 0.5 },
        { volume: 0.7, pitch: r.changed.length > 1 ? 1.6 : 1.2 });
    }
  }
  if (g.board.isOver()) saveGame(g);
}

function lose(g, r, actor) {
  g.endMs = Date.now();
  pauseTimer(g, g.endMs);
  const dim = world.getDimension(g.dim);
  const at = { x: g.minX + r.mineX + 0.5, y: g.y + 1, z: g.minZ + r.mineZ + 0.5 };
  const cfg = settings();
  if (cfg.mineMode === "harmless") {
    dim.spawnParticle("minecraft:huge_explosion_emitter", at);
    dim.playSound("random.explode", at, { volume: 1.5 });
  } else {
    // Hurts and knocks back nearby players and mobs, never breaks blocks.
    dim.createExplosion(at, Math.max(0.1, Number(cfg.explosionPower) || 1), { breaksBlocks: false, causesFire: false });
  }
  const who = actor ? actor.name : "Someone";
  message(g, `§cBOOM! ${who} stepped on a mine after ${formatTime(elapsedSeconds(g))}. Game over.${clearHint()}`);
}

function win(g) {
  g.endMs = Date.now();
  pauseTimer(g, g.endMs);
  const seconds = elapsedSeconds(g);
  const dim = world.getDimension(g.dim);
  const cx = g.minX + g.board.sizeX / 2;
  const cz = g.minZ + g.board.sizeZ / 2;
  const sparks = Math.min(160, g.board.sizeX * g.board.sizeZ);
  for (let i = 0; i < sparks; i++) {
    const x = g.minX + Math.random() * g.board.sizeX;
    const z = g.minZ + Math.random() * g.board.sizeZ;
    dim.spawnParticle(i % 3 === 0 ? "minecraft:endrod" : "minecraft:villager_happy", { x, y: g.y + 1.3 + Math.random(), z });
  }
  dim.playSound("random.levelup", { x: cx, y: g.y + 1, z: cz }, { volume: 1 });
  dim.playSound("firework.twinkle", { x: cx, y: g.y + 3, z: cz }, { volume: 1 });

  const names = Object.values(g.participants).join(" + ");
  message(g, `§6§l${"Cleared!"}§r§6 ${label(g)} solved in ${formatTime(seconds)} by ${names}.`);
  if (g.difficulty !== "custom") {
    const rank = submitScore(g.difficulty, names, seconds);
    const name = DIFFICULTIES[g.difficulty].name;
    if (rank === 1) message(g, `§d§lNew ${name} record!`);
    else if (rank > 0) message(g, `§bThat's #${rank} on the ${name} best times.`);
  }
  giveRewards(g);
  if (clearHint()) message(g, `§7${clearHint().trim()}`);
}

function clearHint() {
  const delay = Number(settings().cleanupDelaySeconds);
  return delay > 0 ? ` The board clears in ${delay} seconds.` : " Use /minefield:clear to remove the board.";
}

function giveRewards(g) {
  const list = settings().rewards[g.difficulty] ?? [];
  if (!list.length) return;
  const ids = Object.keys(g.participants);
  const wanted = settings().rewardAllParticipants ? ids : ids.slice(-1);
  for (const player of world.getAllPlayers()) {
    if (!wanted.includes(player.id)) continue;
    /** @type {import("@minecraft/server").RawMessage[]} */
    const got = [];
    for (const [itemId, count] of list) {
      let left = Math.floor(Number(count));
      if (!(left > 0)) continue;
      let probe;
      try {
        probe = new ItemStack(itemId, 1);
      } catch {
        console.warn(`[MineField] unknown reward item: ${itemId}`);
        continue;
      }
      while (left > 0) {
        const n = Math.min(left, probe.maxAmount);
        const stack = new ItemStack(itemId, n);
        const leftover = player.getComponent("minecraft:inventory")?.container?.addItem(stack);
        if (leftover) player.dimension.spawnItem(leftover, player.location);
        left -= n;
      }
      got.push({ text: `${count}x ` }, { translate: probe.localizationKey });
    }
    if (got.length) {
      /** @type {import("@minecraft/server").RawMessage[]} */
      const parts = [{ text: "§aReward: " }];
      got.forEach((part, i) => {
        if (i > 0 && i % 2 === 0) parts.push({ text: ", " });
        parts.push(part);
      });
      player.sendMessage({ rawtext: parts });
    }
  }
}

// ------------------------------------------------------------------ best times

const KEEP_SCORES = 10;

function scores() {
  return parseJson(world.getDynamicProperty(`${NS}:scores`), {});
}

/** Records a time and returns its 1-based rank, or -1 if it didn't make the list. */
function submitScore(difficulty, players, seconds) {
  const all = scores();
  const list = all[difficulty] ?? [];
  const entry = { players, seconds: Math.round(seconds * 10) / 10, date: new Date().toISOString().slice(0, 10) };
  list.push(entry);
  list.sort((a, b) => a.seconds - b.seconds);
  list.splice(KEEP_SCORES);
  all[difficulty] = list;
  world.setDynamicProperty(`${NS}:scores`, JSON.stringify(all));
  const rank = list.indexOf(entry);
  return rank < 0 ? -1 : rank + 1;
}

function scoreLines(difficulty) {
  const list = scores()[difficulty] ?? [];
  if (!list.length) return ["  No times yet."];
  return list.map((e, i) => `  ${i + 1}. ${formatTime(e.seconds)}  ${e.players}  §7${e.date}§r`);
}

// ------------------------------------------------------------------ talking to players

/** Sends a chat message to everyone taking part or standing near the board. */
function message(g, text) {
  for (const p of world.getAllPlayers()) {
    if (p.id in g.participants || p.id === g.creator || isNear(g, p.dimension.id, p.location, 16)) p.sendMessage(text);
  }
}

function statusLine(g) {
  const b = g.board;
  let state;
  let color = "§f";
  if (b.status === B.READY) state = "Step on any tile to begin";
  else if (b.status === B.PLAYING) state = `Time ${formatTime(elapsedSeconds(g))}${g.runningSince >= 0 ? "" : " (paused)"}`;
  else if (b.status === B.WON) {
    state = `Cleared in ${formatTime(elapsedSeconds(g))}`;
    color = "§6";
  } else {
    state = "Game over";
    color = "§c";
  }
  return `${color}${label(g)}   Flags ${b.flagCount}/${b.mineCount}   ${state}`;
}

// ------------------------------------------------------------------ player actions

/** Using a tile: plant/remove a flag on a covered tile, or "chord" an open number. */
function useTile(player, pos) {
  ensureLoaded();
  const g = tileOwner(player.dimension.id, pos);
  if (!g || g.board.isOver()) return;
  const gx = pos.x - g.minX;
  const gz = pos.z - g.minZ;

  const reach = Number(settings().flagReach) || 0;
  const px = Math.floor(player.location.x);
  const pz = Math.floor(player.location.z);
  const closeEnough = (reach <= 0 || Math.max(Math.abs(px - pos.x), Math.abs(pz - pos.z)) <= reach)
    && player.location.y >= g.y && player.location.y <= g.y + 3;
  if (!closeEnough) {
    const hint = reach <= 0 ? "Stand on or beside the board to flag tiles."
      : reach === 1 ? "Walk next to that tile first." : `Walk within ${reach} tiles of that one first.`;
    player.onScreenDisplay.setActionBar(`§e${hint}`);
    return;
  }

  join(g, player);
  if (g.board.isOpen(gx, gz)) {
    apply(g, g.board.chord(gx, gz), player);
    return;
  }
  if (!g.board.isFlagged(gx, gz) && someoneStandsOn(g, pos)) {
    player.onScreenDisplay.setActionBar("§eSomeone is standing there.");
    return;
  }
  const r = g.board.toggleFlag(gx, gz);
  apply(g, r, player);
  if (r.changed.length) {
    const planted = g.board.isFlagged(gx, gz);
    player.dimension.playSound(planted ? "place.cloth" : "dig.cloth", { x: pos.x + 0.5, y: pos.y + 1, z: pos.z + 0.5 },
      { volume: 0.9, pitch: planted ? 1.2 : 0.9 });
  }
}

function someoneStandsOn(g, pos) {
  for (const p of world.getDimension(g.dim).getPlayers()) {
    if (isSpectator(p)) continue;
    const under = blockUnder(p);
    if (under.x === pos.x && under.y === pos.y && under.z === pos.z) return true;
  }
  return false;
}

// ------------------------------------------------------------------ every tick

let tick = 0;

system.runInterval(() => {
  try {
    update();
  } catch (e) {
    console.warn(`[MineField] ${e}`);
  }
}, 1);

function update() {
  tick++;
  ensureLoaded();
  for (const g of games) {
    if (g.redraw && !g.clearing && redraw(g)) g.redraw = false;
  }

  if (tick % 40 === 0) giveGuides();
  if (!games.length) return;

  // Stepping on a covered tile reveals it.
  for (const player of world.getAllPlayers()) {
    if (isSpectator(player) || !player.isOnGround || !isAlive(player)) continue;
    const under = blockUnder(player);
    const g = tileOwner(player.dimension.id, under);
    if (!g || g.board.isOver()) continue;
    const gx = under.x - g.minX;
    const gz = under.z - g.minZ;
    if (g.board.isOpen(gx, gz) || g.board.isFlagged(gx, gz)) continue;
    join(g, player);
    apply(g, g.board.reveal(gx, gz), player);
  }

  const now = Date.now();
  if (tick % 10 === 0) {
    for (const g of games) {
      // The clock only runs while someone is at the board.
      const near = world.getAllPlayers().some((p) => !isSpectator(p) && isNear(g, p.dimension.id, p.location, 16));
      if (near) g.lastVisitedMs = now;
      if (g.board.status === B.PLAYING) {
        if (near) resumeTimer(g, now);
        else pauseTimer(g, now);
      }
    }
    for (const player of world.getAllPlayers()) {
      const g = games.find((game) => !game.clearing && isNear(game, player.dimension.id, player.location, 6));
      if (g) player.onScreenDisplay.setActionBar(statusLine(g));
    }
  }

  if (tick % 20 === 0) cleanUp(now);
  if (tick % 100 === 0) saveAll();
}

function cleanUp(now) {
  const cfg = settings();
  const delay = Number(cfg.cleanupDelaySeconds) || 0;
  const untouchedLimit = (Number(cfg.untouchedBoardMinutes) || 0) * 60000;
  const abandonedLimit = (Number(cfg.abandonedGameMinutes) || 0) * 60000;
  for (const g of [...games]) {
    if (g.clearing) {
      clearGame(g); // waiting for the area to load
      continue;
    }
    if (g.board.status === B.READY && untouchedLimit > 0 && now - g.createdMs >= untouchedLimit) {
      message(g, `§7Nobody stepped on the ${label(g)} board, so it was cleared away.`);
      clearGame(g);
      continue;
    }
    if (g.board.status === B.PLAYING && abandonedLimit > 0 && now - g.lastVisitedMs >= abandonedLimit) {
      message(g, `§7Nobody came back to the ${label(g)} game, so the board was cleared away.`);
      clearGame(g);
      continue;
    }
    if (g.endMs < 0 || delay <= 0) continue;
    const left = g.endMs + delay * 1000 - now;
    if (!g.cleanupWarned && left <= 10000 && left > 0 && delay > 10) {
      g.cleanupWarned = true;
      dirty.add(g.id);
      message(g, "§7This board clears away in 10 seconds.");
    }
    if (left <= 0) clearGame(g);
  }
}

system.beforeEvents.shutdown.subscribe(() => {
  try {
    const now = Date.now();
    for (const g of games) {
      pauseTimer(g, now);
      saveGame(g);
    }
  } catch {
    // the regular saves already have everything up to the last few seconds
  }
});

// ------------------------------------------------------------------ protecting the board

// Tiles can't be broken while their board is in play (leftover tiles can, to tidy up).
world.beforeEvents.playerBreakBlock.subscribe((event) => {
  if (event.block.typeId !== TILE) return;
  if (!loaded) {
    event.cancel = true; // too early to know whose tile this is; try again in a moment
    return;
  }
  if (tileOwner(event.block.dimension.id, event.block.location)) event.cancel = true;
});

// No building bridges over the minefield.
world.afterEvents.playerPlaceBlock.subscribe(({ player, block }) => {
  if (!aboveOwner(block.dimension.id, block.location)) return;
  const refund = player.getGameMode() === GameMode.Creative ? undefined : block.permutation.getItemStack(1);
  block.setPermutation(BlockPermutation.resolve("minecraft:air"));
  if (refund) player.getComponent("minecraft:inventory")?.container?.addItem(refund);
  player.onScreenDisplay.setActionBar("§eNo building over the minefield!");
});

// ------------------------------------------------------------------ kit, guide and tiles

const kitChoice = new Map(); // player id -> "beginner" | "intermediate" | "expert"
const lastUseOn = new Map(); // player id -> tick, so using the kit on a block doesn't also count as using it in the air

function choiceOf(player) {
  return kitChoice.get(player.id) ?? "beginner";
}

function cycleKit(player) {
  const next = PRESETS[(PRESETS.indexOf(choiceOf(player)) + 1) % PRESETS.length];
  kitChoice.set(player.id, next);
  const d = DIFFICULTIES[next];
  player.onScreenDisplay.setActionBar(`§bMineField Kit: ${d.name} (${d.width}x${d.depth}, ${d.mines} mines)`);
}

function kitUsedOnGround(player, block) {
  lastUseOn.set(player.id, tick);
  if (player.isSneaking) {
    cycleKit(player);
    return;
  }
  if (tileOwner(player.dimension.id, block.location)) return; // that's a flag click
  if (!canStart(player)) {
    player.sendMessage("§cYou don't have permission to start MineField games here.");
    return;
  }
  const key = choiceOf(player);
  const d = DIFFICULTIES[key];
  const error = startGame(player, block.location, facingOf(player), key, d.width, d.depth, d.mines);
  if (error) player.sendMessage(`§c${error}`);
}

function kitUsedInAir(player) {
  system.run(() => {
    if (tick - (lastUseOn.get(player.id) ?? -100) <= 2) return; // that press was on a block
    if (player.isSneaking) {
      cycleKit(player);
      return;
    }
    const d = DIFFICULTIES[choiceOf(player)];
    player.onScreenDisplay.setActionBar(`§eKit set to ${d.name}. Use it on the ground to lay the board (sneak to change).`);
  });
}

/** Runs one startup registration on its own, so a problem with one (logged) can't stop the others. */
function register(what, fn) {
  try {
    fn();
  } catch (e) {
    console.error(`[MineField] couldn't register ${what}: ${e}`);
  }
}

// The kit, the guide and the tiles listen to the world's own use events (the same ones the other
// ZacMods add-ons use). The tiles also keep a block component as a backup; one press can reach
// both, so `firstReport` lets only the first of them act.
const tileClicks = new Map(); // player id -> { tick, from }

/** Runs a player's action; if it fails, says so in chat (and the content log) instead of failing silently. */
function guarded(player, fn) {
  const report = (e) => {
    console.error(`[MineField] ${e}\n${e?.stack ?? ""}`);
    try {
      player.sendMessage(`§c[MineField] Something went wrong: ${e}. Please report this to ZacMods.`);
    } catch {
      // the player left
    }
  };
  try {
    const result = fn();
    if (result && typeof result.catch === "function") result.catch(report);
  } catch (e) {
    report(e);
  }
}

function firstReport(player, from) {
  const last = tileClicks.get(player.id);
  if (last && last.tick === tick && last.from !== from) return false;
  tileClicks.set(player.id, { tick, from });
  return true;
}

register("the kit and guide (use in the air)", () => world.beforeEvents.itemUse.subscribe(({ source, itemStack }) => {
  if (!(source instanceof Player)) return;
  if (itemStack.typeId === KIT) system.run(() => guarded(source, () => kitUsedInAir(source)));
  else if (itemStack.typeId === GUIDE) system.run(() => guarded(source, () => openGuide(source)));
}));

register("the kit and tiles (use on a block)", () => world.beforeEvents.playerInteractWithBlock.subscribe((event) => {
  const { player, block, itemStack, isFirstEvent } = event;
  if (isFirstEvent === false) return; // holding the button down repeats the event
  const isTile = block.typeId === TILE;
  const location = block.location;
  const ground = { location, typeId: block.typeId };
  const holdingKit = itemStack?.typeId === KIT;
  if (!isTile && !holdingKit) return;
  system.run(() => guarded(player, () => {
    if (holdingKit) kitUsedOnGround(player, ground);
    if (isTile && firstReport(player, "world")) useTile(player, location);
  }));
}));

system.beforeEvents.startup.subscribe(({ blockComponentRegistry, customCommandRegistry }) => {
  register("the tiles", () => blockComponentRegistry.registerCustomComponent(TILE_CLICK, {
    onPlayerInteract: ({ block, player }) => {
      if (!player) return;
      const location = block.location;
      system.run(() => guarded(player, () => {
        if (firstReport(player, "component")) useTile(player, location);
      }));
    },
  }));
  register("the commands", () => registerCommands(customCommandRegistry));
});

/** The first time a player has a kit, they also get the guide. */
function giveGuides() {
  for (const player of world.getAllPlayers()) {
    if (player.getDynamicProperty(`${NS}:got_guide`)) continue;
    const inv = player.getComponent("minecraft:inventory")?.container;
    if (!inv) continue;
    let hasKit = false;
    for (let i = 0; i < inv.size && !hasKit; i++) hasKit = inv.getItem(i)?.typeId === KIT;
    if (!hasKit) continue;
    player.setDynamicProperty(`${NS}:got_guide`, true);
    giveGuide(player);
    player.sendMessage("§aYou got the MineField Guide too. Use it any time for the rules, best times and settings.");
  }
}

function giveGuide(player) {
  const stack = new ItemStack(GUIDE, 1);
  const leftover = player.getComponent("minecraft:inventory")?.container?.addItem(stack);
  if (leftover) player.dimension.spawnItem(leftover, player.location);
}

// ------------------------------------------------------------------ guide and settings screens

async function show(player, form) {
  for (let attempt = 0; attempt < 20; attempt++) {
    const response = await form.show(player);
    if (response.cancelationReason !== FormCancelationReason.UserBusy) return response;
    await new Promise((resolve) => system.runTimeout(() => resolve(undefined), 5));
  }
  return undefined;
}

async function page(player, title, body) {
  const response = await show(player, new ActionFormData().title(title).body(body).button("Back"));
  return !!response && !response.canceled;
}

async function openGuide(player) {
  const untouched = Number(settings().untouchedBoardMinutes) || 0;
  const form = new ActionFormData()
    .title("MineField Guide")
    .body("A mine-sweeping puzzle you play on foot.\n\nUse a MineField Kit on the ground to lay a board in front of you. Sneak and use it to change difficulty.")
    .button("How to play")
    .button("Best times")
    .button("Settings")
    .button("Shortcuts");
  const response = await show(player, form);
  if (!response || response.canceled) return;
  let back = false;
  if (response.selection === 0) {
    back = await page(player, "How to play", [
      "§lStepping§r",
      "Walk onto a green tile to reveal it. A number shows how many mines touch that tile.",
      "Your first step is always safe. Empty areas open up by themselves.",
      "",
      "§lFlags§r",
      "Use (right-click or tap) any tile you can reach to plant or remove a flag. Nobody can walk onto a flag.",
      "Use a number when all its mines are flagged to open the rest around it.",
      "",
      "§lDifficulties§r",
      ...PRESETS.map((k) => `${DIFFICULTIES[k].name}: ${DIFFICULTIES[k].width}x${DIFFICULTIES[k].depth}, ${DIFFICULTIES[k].mines} mines`),
      "",
      "§lGood to know§r",
      "Boards are saved with the world.",
      "The timer pauses when nobody is near the board.",
      ...(untouched > 0 ? [`A board nobody steps on clears after ${untouched} minutes.`] : []),
      "Best times are shared by everyone in this world.",
    ].join("\n"));
  } else if (response.selection === 1) {
    back = await page(player, "Best times", PRESETS.map((k) => [`§l${DIFFICULTIES[k].name}§r`, ...scoreLines(k), ""].join("\n")).join("\n"));
  } else if (response.selection === 2) {
    back = canChangeSettings(player) ? await openSettings(player) : await page(player, "Settings", settingsSummary());
  } else if (response.selection === 3) {
    back = await openShortcuts(player);
  }
  if (back) system.run(() => openGuide(player));
}

function settingsSummary() {
  const s = settings();
  return [
    `Mine blasts: ${s.mineMode === "harmless" ? "harmless (effects only)" : `hurt players (strength ${s.explosionPower})`}`,
    `Flag reach: ${Number(s.flagReach) > 0 ? `${s.flagReach} tiles` : "any tile you can reach"}`,
    `Finished boards clear after: ${Number(s.cleanupDelaySeconds) > 0 ? `${s.cleanupDelaySeconds} seconds` : "never (use /minefield:clear)"}`,
    `Who can start games: ${s.startPermission === "operators" ? "operators" : "everyone"}`,
    "",
    "Only operators (the world's owner in single player) can change these.",
  ].join("\n");
}

async function openShortcuts(player) {
  const form = new ActionFormData().title("Shortcuts")
    .button("Start Beginner").button("Start Intermediate").button("Start Expert")
    .button("Clear nearest board").button("Best times in chat").button("Back");
  const response = await show(player, form);
  if (!response || response.canceled) return false;
  const pick = response.selection;
  if (pick !== undefined && pick <= 2) startInFront(player, PRESETS[pick]);
  else if (pick === 3) clearNearest(player);
  else if (pick === 4) sendScores(player);
  return pick === 5;
}

function rewardText(list) {
  return (list ?? []).map(([id, n]) => `${id.replace(/^minecraft:/, "")} ${n}`).join(", ");
}

function parseRewards(text) {
  const out = [];
  for (const part of String(text).split(",")) {
    const bits = part.trim().split(/\s+/).filter(Boolean);
    if (!bits.length) continue;
    const id = bits[0].includes(":") ? bits[0] : `minecraft:${bits[0]}`;
    const n = bits.length > 1 ? Math.floor(Number(bits[1])) : 1;
    if (!(n > 0)) throw new Error(`"${part.trim()}" needs a count above 0`);
    try {
      new ItemStack(id, 1);
    } catch {
      throw new Error(`"${id}" isn't an item`);
    }
    out.push([id, n]);
  }
  return out;
}

async function openSettings(player) {
  const s = settings();
  const form = new ModalFormData()
    .title("MineField Settings")
    .toggle("Mine blasts hurt players (off: effects only)", { defaultValue: s.mineMode !== "harmless" })
    .textField("Blast strength (TNT is 4)", "1.0", { defaultValue: String(s.explosionPower) })
    .textField("Flag reach in tiles (0 = any tile you can reach)", "0", { defaultValue: String(s.flagReach) })
    .textField("Seconds before a finished board clears (0 = never)", "60", { defaultValue: String(s.cleanupDelaySeconds) })
    .textField("Minutes before an untouched board clears (0 = never)", "10", { defaultValue: String(s.untouchedBoardMinutes) })
    .textField("Minutes a game can be left alone before it clears (0 = never)", "30", { defaultValue: String(s.abandonedGameMinutes) })
    .toggle("Only operators can start games", { defaultValue: s.startPermission === "operators" })
    .textField("Largest custom board side", "40", { defaultValue: String(s.maxCustomSize) })
    .toggle("Mark wrong flags with a red X after a loss", { defaultValue: !!s.showWrongFlags })
    .toggle("Reward everyone who played (off: only the last to join)", { defaultValue: !!s.rewardAllParticipants })
    .textField("Beginner reward", "emerald 2", { defaultValue: rewardText(s.rewards.beginner) })
    .textField("Intermediate reward", "diamond 2, emerald 4", { defaultValue: rewardText(s.rewards.intermediate) })
    .textField("Expert reward", "diamond 6, emerald 12", { defaultValue: rewardText(s.rewards.expert) })
    .textField("Custom board reward", "emerald 1", { defaultValue: rewardText(s.rewards.custom) })
    .submitButton("Save");
  const response = await show(player, form);
  if (!response || response.canceled || !response.formValues) return true;
  const v = response.formValues;
  const number = (value, name, min, max) => {
    const n = Number(value);
    if (!Number.isFinite(n) || n < min || n > max) throw new Error(`${name} must be a number from ${min} to ${max}`);
    return n;
  };
  try {
    const next = {
      ...s,
      mineMode: v[0] ? "explosion" : "harmless",
      explosionPower: number(v[1], "Blast strength", 0.1, 10),
      flagReach: Math.floor(number(v[2], "Flag reach", 0, 64)),
      cleanupDelaySeconds: Math.floor(number(v[3], "Seconds before a finished board clears", 0, 86400)),
      untouchedBoardMinutes: Math.floor(number(v[4], "Minutes before an untouched board clears", 0, 100000)),
      abandonedGameMinutes: Math.floor(number(v[5], "Minutes a game can be left alone", 0, 100000)),
      startPermission: v[6] ? "operators" : "everyone",
      maxCustomSize: Math.floor(number(v[7], "Largest custom board side", 2, 64)),
      showWrongFlags: !!v[8],
      rewardAllParticipants: !!v[9],
      rewards: {
        beginner: parseRewards(v[10]),
        intermediate: parseRewards(v[11]),
        expert: parseRewards(v[12]),
        custom: parseRewards(v[13]),
      },
    };
    saveSettings(next);
    for (const g of games) if (g.board.status === B.LOST) redraw(g); // wrong-flag marks follow the setting
    player.sendMessage("§aMineField settings saved.");
  } catch (e) {
    player.sendMessage(`§cSettings not saved: ${e.message}.`);
  }
  return true;
}

// ------------------------------------------------------------------ commands

function startInFront(player, key, width, depth, mines) {
  if (!canStart(player)) {
    player.sendMessage("§cYou don't have permission to start MineField games here.");
    return;
  }
  let w;
  let d;
  let m;
  if (key !== "custom") {
    ({ width: w, depth: d, mines: m } = DIFFICULTIES[key]);
  } else {
    const max = Number(settings().maxCustomSize) || 40;
    if (!(width >= 2 && depth >= 2 && mines >= 1)) {
      player.sendMessage("§cUse /minefield:start custom <width> <depth> <mines>, for example /minefield:start custom 12 12 20.");
      return;
    }
    if (width > max || depth > max) {
      player.sendMessage(`§cCustom boards can be at most ${max} tiles on a side (change it in the guide's Settings).`);
      return;
    }
    if (mines >= width * depth) {
      player.sendMessage(`§cThat's too many mines for a ${width}x${depth} board (max ${width * depth - 1}).`);
      return;
    }
    [w, d, m] = [width, depth, mines];
  }
  const facing = facingOf(player);
  // The board starts two blocks in front of you, at the level of the ground you're standing on.
  const ground = blockUnder(player);
  const [sx, sz] = STEP[facing];
  const error = startGame(player, { x: ground.x + 2 * sx, y: ground.y, z: ground.z + 2 * sz }, facing, key, w, d, m);
  if (error) player.sendMessage(`§c${error}`);
}

function clearNearest(player) {
  ensureLoaded();
  const g = nearest(player, 32);
  if (!g) {
    player.sendMessage("§cThere's no MineField board near you.");
    return;
  }
  if (!(g.board.isOver() || g.creator === player.id || isOp(player))) {
    player.sendMessage("§cOnly the player who started this game (or an operator) can clear it before it ends.");
    return;
  }
  player.sendMessage(clearGame(g) ? "§aBoard cleared and the ground put back." : "§eThe board will clear as soon as its area is loaded.");
}

function sendScores(player, only) {
  for (const key of only ? [only] : PRESETS) {
    player.sendMessage(`§6${DIFFICULTIES[key].name} best times`);
    for (const line of scoreLines(key)) player.sendMessage(line);
  }
}

const HELP = [
  "§6MineField commands",
  "/minefield:start [beginner|intermediate|expert]: lay a board in front of you",
  "/minefield:start custom <width> <depth> <mines>: a custom-size board",
  "/minefield:clear: remove the nearest board and put the ground back",
  "/minefield:clear all: operators only, remove every board",
  "/minefield:scores [difficulty]: best times in chat",
  "/minefield:guide: get a MineField Guide",
  "/minefield:explosions [on|off]: show or change whether mine blasts hurt",
  "/minefield:settings: open the settings (operators)",
];

function registerCommands(registry) {
  registry.registerEnum(`${NS}:difficulty`, ["beginner", "intermediate", "expert", "custom"]);
  registry.registerEnum(`${NS}:all`, ["all"]);
  registry.registerEnum(`${NS}:onoff`, ["on", "off"]);
  const base = { permissionLevel: CommandPermissionLevel.Any, cheatsRequired: false };
  const asPlayer = (fn) => (origin, ...args) => {
    const player = origin.sourceEntity;
    if (!(player instanceof Player)) return { status: CustomCommandStatus.Failure, message: "Only players can use this." };
    system.run(() => fn(player, ...args));
    return { status: CustomCommandStatus.Success };
  };

  registry.registerCommand({
    ...base,
    name: `${NS}:start`,
    description: "Lay a MineField board in front of you.",
    optionalParameters: [
      { type: CustomCommandParamType.Enum, name: `${NS}:difficulty` },
      { type: CustomCommandParamType.Integer, name: "width" },
      { type: CustomCommandParamType.Integer, name: "depth" },
      { type: CustomCommandParamType.Integer, name: "mines" },
    ],
  }, asPlayer((player, key, width, depth, mines) => startInFront(player, key ?? "beginner", width, depth, mines)));

  registry.registerCommand({
    ...base,
    name: `${NS}:clear`,
    description: "Remove the nearest MineField board and put the ground back.",
    optionalParameters: [{ type: CustomCommandParamType.Enum, name: `${NS}:all` }],
  }, asPlayer((player, all) => {
    if (all !== "all") {
      clearNearest(player);
      return;
    }
    if (!isOp(player)) {
      player.sendMessage("§cOnly operators can clear every board.");
      return;
    }
    ensureLoaded();
    const n = games.length;
    let waiting = 0;
    for (const g of [...games]) if (!clearGame(g)) waiting++;
    player.sendMessage(n === 0 ? "§aThere are no MineField boards to clear."
      : `§aCleared ${n - waiting} board(s).${waiting ? ` ${waiting} more will clear as soon as their areas are loaded.` : ""}`);
  }));

  registry.registerCommand({
    ...base,
    name: `${NS}:scores`,
    description: "Show MineField best times.",
    optionalParameters: [{ type: CustomCommandParamType.Enum, name: `${NS}:difficulty` }],
  }, asPlayer((player, key) => sendScores(player, key && key !== "custom" ? key : undefined)));

  registry.registerCommand({ ...base, name: `${NS}:guide`, description: "Get a MineField Guide." },
    asPlayer((player) => giveGuide(player)));

  registry.registerCommand({ ...base, name: `${NS}:settings`, description: "Open the MineField settings." },
    asPlayer((player) => {
      if (canChangeSettings(player)) openSettings(player);
      else player.sendMessage("§cOnly operators can change MineField settings.");
    }));

  registry.registerCommand({
    ...base,
    name: `${NS}:explosions`,
    description: "Show or change whether MineField mine blasts hurt players.",
    optionalParameters: [{ type: CustomCommandParamType.Enum, name: `${NS}:onoff` }],
  }, asPlayer((player, value) => {
    if (value === undefined) {
      player.sendMessage(`§eMine blasts are ${settings().mineMode === "harmless" ? "harmless (effects only)" : "on: they hurt nearby players"}.`);
      return;
    }
    if (!canChangeSettings(player)) {
      player.sendMessage("§cOnly operators can change MineField settings.");
      return;
    }
    saveSettings({ ...settings(), mineMode: value === "on" ? "explosion" : "harmless" });
    player.sendMessage(value === "on" ? "§aMine blasts now hurt nearby players." : "§aMine blasts are now harmless (effects only).");
  }));

  registry.registerCommand({ ...base, name: `${NS}:help`, description: "List the MineField commands." },
    asPlayer((player) => HELP.forEach((line) => player.sendMessage(line))));
}
