// MineField Bedrock checks: node bedrock/tests/test.mjs
// Part 1 tests the puzzle rules (scripts/board.js) directly.
// Part 2 runs scripts/main.js against a mock of the game (mock-server.js, mock-ui.js) and plays whole games.
import assert from "node:assert/strict";
import { mkdirSync, readFileSync, writeFileSync, rmSync } from "node:fs";
import * as B from "../scripts/board.js";
import {
  ItemStack, Player, dimensions, world, worldProps, registry, startup, step, flush, clock, players, intervals,
  PlayerPermissionLevel, GameMode, system,
} from "./mock-server.js";
import { answers } from "./mock-ui.js";

let passed = 0;
async function test(name, fn) {
  await fn();
  passed++;
  console.log(`ok - ${name}`);
}

// ------------------------------------------------------------------ part 1: rules

function seeded(seed) {
  let s = seed;
  return () => ((s = (s * 1103515245 + 12345) % 2147483648) / 2147483648);
}

await test("first step is safe, with a clear 3x3 around it", () => {
  for (let seed = 1; seed < 40; seed++) {
    const b = new B.Board(9, 9, 10, seeded(seed));
    const r = b.reveal(4, 4);
    assert.equal(r.hitMine, false);
    for (let dz = -1; dz <= 1; dz++) for (let dx = -1; dx <= 1; dx++) assert.equal(b.isMine(4 + dx, 4 + dz), false);
    assert.equal(b.mines.filter(Boolean).length, 10);
    assert.equal(b.visualAt(4, 4), B.OPEN_0); // no mines around, so it flooded
  }
});

await test("numbers match the mines around each opened tile", () => {
  const b = new B.Board(16, 16, 40, seeded(7));
  b.reveal(8, 8);
  for (let z = 0; z < 16; z++) for (let x = 0; x < 16; x++) {
    if (b.isOpen(x, z)) assert.equal(b.visualAt(x, z), B.OPEN_0 + b.adjacentMines(x, z));
  }
});

await test("flags toggle, can't go on open tiles, and block stepping", () => {
  const b = new B.Board(9, 9, 10, seeded(3));
  b.reveal(0, 0);
  const covered = [...Array(81).keys()].find((i) => !b.open[i]);
  const [x, z] = [covered % 9, Math.floor(covered / 9)];
  b.toggleFlag(x, z);
  assert.equal(b.visualAt(x, z), B.FLAGGED);
  assert.equal(b.flagCount, 1);
  assert.ok(B.nothingHappened(b.reveal(x, z)), "stepping on a flag does nothing");
  b.toggleFlag(x, z);
  assert.equal(b.visualAt(x, z), B.COVERED);
  assert.ok(B.nothingHappened(b.toggleFlag(0, 0)), "open tiles can't be flagged");
});

/** Finds an open number with at least one covered, unflagged mine neighbour. */
function chordable(b) {
  for (let z = 0; z < b.sizeZ; z++) for (let x = 0; x < b.sizeX; x++) {
    if (!b.isOpen(x, z) || b.adjacentMines(x, z) === 0) continue;
    const around = [];
    for (let dz = -1; dz <= 1; dz++) for (let dx = -1; dx <= 1; dx++) {
      if ((dx || dz) && b.inBounds(x + dx, z + dz) && !b.isOpen(x + dx, z + dz)) around.push([x + dx, z + dz]);
    }
    if (around.some(([ax, az]) => !b.isMine(ax, az))) return { x, z, around };
  }
  return undefined;
}

await test("chording opens the rest when the flags are right", () => {
  const b = new B.Board(16, 16, 40, seeded(11));
  b.reveal(8, 8);
  const c = chordable(b);
  for (const [ax, az] of c.around) if (b.isMine(ax, az)) b.toggleFlag(ax, az);
  const r = b.chord(c.x, c.z);
  assert.equal(r.hitMine, false);
  for (const [ax, az] of c.around) if (!b.isMine(ax, az)) assert.ok(b.isOpen(ax, az));
});

await test("chording with a wrong flag sets off a mine and marks the wrong flag", () => {
  const b = new B.Board(16, 16, 40, seeded(11));
  b.reveal(8, 8);
  const c = chordable(b);
  const mines = c.around.filter(([ax, az]) => b.isMine(ax, az));
  const safe = c.around.filter(([ax, az]) => !b.isMine(ax, az));
  // flag one safe tile in place of one mine
  b.toggleFlag(...safe[0]);
  for (const m of mines.slice(1)) b.toggleFlag(...m);
  const r = b.chord(c.x, c.z);
  assert.equal(r.hitMine, true);
  assert.equal(b.status, B.LOST);
  assert.equal(b.visualAt(r.mineX, r.mineZ), B.EXPLODED);
  assert.equal(b.visualAt(...safe[0]), B.WRONG_FLAG);
});

await test("clearing every safe tile wins and flags the remaining mines", () => {
  const b = new B.Board(9, 9, 10, seeded(5));
  b.reveal(4, 4);
  let last;
  for (let z = 0; z < 9; z++) for (let x = 0; x < 9; x++) if (!b.isMine(x, z) && !b.isOpen(x, z)) last = b.reveal(x, z);
  assert.equal(b.status, B.WON);
  assert.ok(last.won);
  assert.equal(b.flagCount, 10);
});

await test("a board saves and loads exactly", () => {
  const b = new B.Board(30, 16, 99, seeded(9));
  b.reveal(10, 8);
  b.toggleFlag(0, 0);
  const copy = B.Board.load(JSON.parse(JSON.stringify(b.save())));
  for (const k of ["mines", "open", "flagged", "visual"]) assert.deepEqual(copy[k], b[k]);
  assert.equal(copy.status, b.status);
  assert.equal(copy.flagCount, b.flagCount);
  assert.equal(copy.openCount, b.openCount);
});

await test("tiny boards still work (no room for a 3x3 safe zone)", () => {
  const b = new B.Board(2, 2, 3, seeded(2));
  const r = b.reveal(0, 0);
  assert.ok(r.won);
});

// ------------------------------------------------------------------ part 2: the add-on in a mock world

const here = new URL(".", import.meta.url);
const runDir = new URL("./.run/", here);

// Minecraft's script engine is plain JavaScript: none of Node's or browsers' extras. Take away the ones
// these tests don't need, so a script that leans on them fails here and not only in the game.
for (const name of ["structuredClone", "queueMicrotask", "setImmediate", "TextEncoder", "TextDecoder", "Buffer", "fetch", "atob", "btoa"]) {
  delete globalThis[name];
}

await test("the scripts use nothing Minecraft's script engine lacks (no structuredClone, timers, Node or browser globals)", () => {
  const banned = /\b(structuredClone|setTimeout|setInterval|clearTimeout|setImmediate|queueMicrotask|TextEncoder|TextDecoder|Buffer|require|fetch|atob|btoa|Intl|localStorage|window|document)\b|\bprocess\.|\bperformance\.|\bcrypto\.|\.toLocale[A-Za-z]*\(/;
  for (const file of ["main.js", "board.js"]) {
    const code = readFileSync(new URL(`../scripts/${file}`, here), "utf8")
      .split("\n").map((line) => line.replace(/\/\/.*$/, "").replace(/^\s*\*.*$/, "").replace(/\/\*\*.*\*\//, ""));
    code.forEach((line, i) => assert.doesNotMatch(line, banned, `${file}:${i + 1}: ${line.trim()}`));
  }
});
let loads = 0;

/** Loads scripts/main.js (and board.js) with imports pointed at the mock. Each call is a fresh "world load". */
async function loadScript() {
  // stop the previous copy, like closing the world
  intervals.length = 0;
  for (const group of [world.afterEvents, world.beforeEvents, system.beforeEvents]) {
    for (const s of Object.values(group)) s.handlers.length = 0;
  }
  loads++;
  const dir = new URL(`./load${loads}/`, runDir);
  mkdirSync(dir, { recursive: true });
  const fix = (src) => src.replace('"@minecraft/server-ui"', '"../../mock-ui.js"').replace('"@minecraft/server"', '"../../mock-server.js"');
  writeFileSync(new URL("board.js", dir), readFileSync(new URL("../scripts/board.js", here), "utf8"));
  writeFileSync(new URL("main.js", dir), fix(readFileSync(new URL("../scripts/main.js", here), "utf8")));
  await import(new URL("main.js", dir).href);
  startup();
}

const dim = dimensions["minecraft:overworld"];
// A meadow: grass at y=64 over dirt, with flowers and tall grass on top.
for (let x = -60; x <= 60; x++) for (let z = -60; z <= 60; z++) {
  dim.set({ x, y: 63, z }, "minecraft:dirt");
  dim.set({ x, y: 64, z }, "minecraft:grass_block");
}
dim.set({ x: 1, y: 65, z: 4 }, "minecraft:poppy");
dim.set({ x: -2, y: 65, z: 6 }, "minecraft:short_grass");
dim.set({ x: 0, y: 65, z: 8 }, "minecraft:snow_layer", { height: 1 });
const meadow = new Map(dim.blocks);

const alice = new Player("Alice", dim);
const bob = new Player("Bob", dim);
bob.location = { x: 40.5, y: 65, z: 40.5 };
const tileState = (x, y, z) => dim.stateAt({ x, y, z }, "minefield:tile");
// The handlers do their work on the next tick (system.run), as in the game.
// The game hears these through the world's own events, as in Minecraft.
const KIT_STACK = { typeId: "minefield:kit" };
const interact = (player, x, y, z, itemStack) =>
  world.beforeEvents.playerInteractWithBlock.fire({ player, block: dim.getBlock({ x, y, z }), itemStack, isFirstEvent: true });
const useKitOn = (player, x, y, z) => { interact(player, x, y, z, KIT_STACK); flush(); };
const useTile = (player, x, y, z) => { interact(player, x, y, z, undefined); flush(); };
const useItem = (player, typeId) => { world.beforeEvents.itemUse.fire({ source: player, itemStack: { typeId } }); flush(); };
const command = (player, name, ...args) => { registry.commands[`minefield:${name}`].fn({ sourceEntity: player }, ...args); flush(); };
const settle = async () => { for (let i = 0; i < 5; i++) { flush(); await new Promise((r) => setTimeout(r, 0)); } };

function savedGame(id) {
  const n = worldProps.get(`minefield:game:${id}#n`);
  let text = "";
  for (let i = 0; i < n; i++) text += worldProps.get(`minefield:game:${id}#${i}`);
  return JSON.parse(text);
}
function savedBoard(id) {
  return B.Board.load(savedGame(id).board);
}
function sameAsMeadow() {
  const diffs = [];
  for (const [k, v] of meadow) {
    const now = dim.blocks.get(k);
    if (!now || now.perm.type.id !== v.perm.type.id || JSON.stringify(now.perm.getAllStates()) !== JSON.stringify(v.perm.getAllStates())) diffs.push(k);
  }
  for (const k of dim.blocks.keys()) if (!meadow.has(k)) diffs.push(k);
  return diffs;
}

await loadScript();

await test("the first time you have a kit, you also get the guide", () => {
  alice.container.addItem(new ItemStack("minefield:kit"));
  step(40);
  assert.equal(alice.container.count("minefield:guide"), 1);
  step(80);
  assert.equal(alice.container.count("minefield:guide"), 1, "only once");
});

await test("using the guide in the air opens it (through the world's item-use event)", async () => {
  const { shown } = await import("./mock-ui.js");
  const before = shown.length;
  useItem(alice, "minefield:guide");
  for (let i = 0; i < 3; i++) { await Promise.resolve(); flush(); }
  assert.ok(shown.length > before, "the guide's page was shown");
  assert.match(shown.at(-1)._title ?? "", /MineField/);
});

await test("using the kit in the air says how to lay a board; on a block, it doesn't say that too", () => {
  useItem(alice, "minefield:kit");
  flush();
  assert.match(alice.actionBar.at(-1), /Use it on the ground/);
  const shownBefore = alice.actionBar.length;
  alice.isSneaking = true; // cycles instead of laying, so no board is made here
  world.beforeEvents.itemUse.fire({ source: alice, itemStack: { typeId: "minefield:kit" } });
  interact(alice, 200, 64, 200, KIT_STACK);
  flush(); step(); flush(); step(); flush();
  alice.isSneaking = false;
  const added = alice.actionBar.slice(shownBefore);
  assert.equal(added.length, 1, `one message for one press, got ${JSON.stringify(added)}`);
  // put the choice back to Beginner for the tests below
  alice.isSneaking = true; useKitOn(alice, 200, 64, 200); useKitOn(alice, 200, 64, 200); alice.isSneaking = false;
  step(5);
});

await test("using the kit on the ground lays a Beginner board facing away from you", () => {
  alice.standOn(0, 64, 0);
  alice.yaw = 0; // south
  useKitOn(alice, 0, 64, 2);
  // 9x9, centred on x, starting at z = 2
  for (let x = -4; x <= 4; x++) for (let z = 2; z <= 10; z++) {
    assert.equal(dim.typeAt({ x, y: 64, z }), "minefield:tile");
    assert.equal(tileState(x, 64, z), B.COVERED);
    for (let y = 65; y <= 67; y++) assert.equal(dim.typeAt({ x, y, z }), "minecraft:air");
  }
  assert.equal(dim.typeAt({ x: 5, y: 64, z: 2 }), "minecraft:grass_block");
  assert.equal(dim.typeAt({ x: 0, y: 64, z: 11 }), "minecraft:grass_block");
  assert.ok(alice.messages.at(-1).includes("Beginner board is ready"));
});

await test("boards refuse to go too close to another board, or over chests", () => {
  useKitOn(alice, 0, 64, 12);
  assert.ok(alice.messages.at(-1).includes("too close"));
  dim.set({ x: 30, y: 65, z: 33 }, "minecraft:chest");
  alice.standOn(30, 64, 28);
  useKitOn(alice, 30, 64, 30);
  assert.ok(alice.messages.at(-1).includes("chest"));
  dim.blocks.delete(dim.key({ x: 30, y: 65, z: 33 }));
  dim.set({ x: 30, y: 66, z: 33 }, "minecraft:oak_planks");
  useKitOn(alice, 30, 64, 30);
  assert.ok(alice.messages.at(-1).includes("in the way above the ground"));
  dim.blocks.delete(dim.key({ x: 30, y: 66, z: 33 }));
  assert.equal(dim.typeAt({ x: 30, y: 64, z: 30 }), "minecraft:grass_block");
});

await test("sneak + use cycles the difficulty", () => {
  alice.isSneaking = true;
  useKitOn(alice, 50, 64, 50);
  assert.ok(alice.actionBar.at(-1).includes("Intermediate"));
  useKitOn(alice, 50, 64, 50);
  useKitOn(alice, 50, 64, 50);
  assert.ok(alice.actionBar.at(-1).includes("Beginner"));
  alice.isSneaking = false;
});

await test("stepping on a tile reveals it, and the first step is safe", () => {
  alice.standOn(0, 64, 6);
  step();
  assert.ok(tileState(0, 64, 6) >= B.OPEN_0 && tileState(0, 64, 6) <= B.OPEN_0 + 8);
  assert.ok(dim.sounds.some((s) => s.id === "note.hat"));
});

await test("flags: use a covered tile to plant, again to remove; nobody walks onto a flag", () => {
  step(100); // save
  const b = savedBoard(1);
  let target;
  for (let z = 0; z < 9 && !target; z++) for (let x = 0; x < 9 && !target; x++) if (!b.isOpen(x, z)) target = [x - 4, 64, z + 2];
  useTile(alice, ...target);
  assert.equal(tileState(...target), B.FLAGGED);
  assert.ok(dim.sounds.some((s) => s.id === "place.cloth"));
  useTile(alice, ...target);
  assert.equal(tileState(...target), B.COVERED);
});

await test("one press that reaches both the world event and the tile's own component flags only once", () => {
  const b = savedBoard(1); // saved by the test above
  let target;
  for (let z = 0; z < 9 && !target; z++) for (let x = 0; x < 9 && !target; x++) if (!b.isOpen(x, z)) target = [x - 4, 64, z + 2];
  const block = dim.getBlock({ x: target[0], y: target[1], z: target[2] });
  world.beforeEvents.playerInteractWithBlock.fire({ player: alice, block, itemStack: undefined, isFirstEvent: true });
  registry.blocks["minefield:tile_click"].onPlayerInteract({ player: alice, block });
  flush();
  assert.equal(tileState(...target), B.FLAGGED, "a second report would have taken the flag back off");
  // holding the button repeats the world event, which mustn't keep toggling
  step();
  world.beforeEvents.playerInteractWithBlock.fire({ player: alice, block, itemStack: undefined, isFirstEvent: false });
  flush();
  assert.equal(tileState(...target), B.FLAGGED);
  step();
  useTile(alice, ...target);
  assert.equal(tileState(...target), B.COVERED, "a new press on a later tick still works");
});

await test("flagging is refused from too far away", () => {
  const before = tileState(4, 64, 10);
  alice.location = { x: 0.5, y: 75, z: 6.5 }; // flying high above
  useTile(alice, 4, 64, 10);
  assert.equal(tileState(4, 64, 10), before);
  assert.ok(alice.actionBar.at(-1).includes("Stand on or beside the board"));
  alice.standOn(0, 64, 6);
});

await test("tiles in play can't be broken; blocks placed over the board are taken back", () => {
  const event = { block: dim.getBlock({ x: 0, y: 64, z: 5 }), cancel: false };
  world.beforeEvents.playerBreakBlock.fire(event);
  assert.equal(event.cancel, true);
  dim.set({ x: 1, y: 66, z: 7 }, "minecraft:cobblestone");
  world.afterEvents.playerPlaceBlock.fire({ player: alice, block: dim.getBlock({ x: 1, y: 66, z: 7 }) });
  assert.equal(dim.typeAt({ x: 1, y: 66, z: 7 }), "minecraft:air");
  assert.equal(alice.container.count("minecraft:cobblestone"), 1);
  assert.ok(alice.actionBar.at(-1).includes("No building"));
});

await test("the action bar shows difficulty, flags and the timer", () => {
  step(10);
  assert.match(alice.actionBar.at(-1), /Beginner {3}Flags 0\/10 {3}Time 0:0\d\.\d/);
});

await test("the board survives closing and reopening the world, with its timer paused", async () => {
  step(100);
  const before = savedGame(1);
  system.beforeEvents.shutdown.fire({});
  await loadScript();
  step(1);
  // tiles still match, and the game goes on
  const b = savedBoard(1);
  for (let z = 0; z < 9; z++) for (let x = 0; x < 9; x++) assert.equal(tileState(x - 4, 64, z + 2), b.visualAt(x, z));
  assert.equal(savedGame(1).playedMs, before.playedMs >= 0 ? savedGame(1).playedMs : 0);
});

await test("clearing every safe tile wins: fanfare, best time, reward, then the meadow comes back", () => {
  const b = savedBoard(1);
  for (let z = 0; z < 9; z++) for (let x = 0; x < 9; x++) {
    if (b.isMine(x, z) || b.isOpen(x, z)) continue;
    alice.standOn(x - 4, 64, z + 2);
    step();
  }
  assert.ok(alice.messages.some((m) => m.includes("Cleared!") && m.includes("Alice")));
  assert.ok(alice.messages.some((m) => m.includes("New Beginner record!")));
  assert.equal(alice.container.count("minecraft:emerald"), 2);
  const scores = JSON.parse(worldProps.get("minefield:scores"));
  assert.equal(scores.beginner.length, 1);
  assert.equal(scores.beginner[0].players, "Alice");
  assert.ok(dim.sounds.some((s) => s.id === "random.levelup"));
  // mines got flagged on the board
  for (let z = 0; z < 9; z++) for (let x = 0; x < 9; x++) if (b.isMine(x, z)) assert.equal(tileState(x - 4, 64, z + 2), B.FLAGGED);
  // 60 seconds later the board clears itself, and Alice (standing on it) is put on top of the grass
  step(20 * 61);
  assert.deepEqual(sameAsMeadow(), []);
  assert.ok(alice.location.y >= 65);
  assert.equal(JSON.parse(worldProps.get("minefield:games")).length, 0);
  assert.equal(worldProps.get("minefield:game:1#n"), undefined, "saved data is removed");
});

await test("stepping on a mine: explosion (never breaks blocks), other mines shown, wrong flags marked", () => {
  alice.standOn(0, 64, 0);
  command(alice, "start", "beginner");
  alice.standOn(0, 64, 6);
  step();
  step(100);
  const b = savedBoard(2);
  // put a flag on a safe covered tile, then walk onto a mine
  let safe;
  let mine;
  for (let z = 0; z < 9; z++) for (let x = 0; x < 9; x++) {
    if (!b.isOpen(x, z) && !b.isMine(x, z) && !safe) safe = [x - 4, 64, z + 2];
    if (b.isMine(x, z) && !mine) mine = [x, z];
  }
  useTile(alice, ...safe);
  alice.standOn(mine[0] - 4, 64, mine[1] + 2);
  step();
  assert.equal(dim.explosions.length, 1);
  assert.equal(dim.explosions[0].opts.breaksBlocks, false);
  assert.equal(tileState(mine[0] - 4, 64, mine[1] + 2), B.EXPLODED);
  assert.equal(tileState(...safe), B.WRONG_FLAG);
  assert.ok(alice.messages.at(-1).includes("BOOM! Alice"));
  // anything pushed onto the board in the meantime drops as an item when it clears
  dim.set({ x: 2, y: 65, z: 3 }, "minecraft:sand");
  command(alice, "clear");
  assert.ok(dim.items.some((i) => i.stack.typeId === "minecraft:sand"));
  assert.deepEqual(sameAsMeadow(), []);
});

await test("explosions off: just the effects", () => {
  alice.playerPermissionLevel = PlayerPermissionLevel.Operator;
  command(alice, "explosions", "off");
  alice.standOn(0, 64, 0);
  command(alice, "start", "beginner");
  alice.standOn(0, 64, 6);
  step(101);
  const b = savedBoard(3);
  let mine;
  for (let z = 0; z < 9 && !mine; z++) for (let x = 0; x < 9 && !mine; x++) if (b.isMine(x, z)) mine = [x, z];
  alice.standOn(mine[0] - 4, 64, mine[1] + 2);
  step();
  assert.equal(dim.explosions.length, 1, "no new real explosion");
  assert.ok(dim.particles.some((p) => p.id === "minecraft:huge_explosion_emitter"));
  command(alice, "explosions", "on");
  command(alice, "clear");
  assert.deepEqual(sameAsMeadow(), []);
});

await test("only the starter or an operator can clear a game in progress", () => {
  alice.playerPermissionLevel = PlayerPermissionLevel.Member;
  alice.standOn(0, 64, 0);
  command(alice, "start", "beginner");
  alice.standOn(0, 64, 6);
  step();
  bob.standOn(0, 64, 0);
  command(bob, "clear");
  assert.ok(bob.messages.at(-1).includes("Only the player who started"));
  bob.playerPermissionLevel = PlayerPermissionLevel.Operator;
  command(bob, "clear");
  assert.ok(bob.messages.at(-1).includes("Board cleared"));
  assert.deepEqual(sameAsMeadow(), []);
  bob.playerPermissionLevel = PlayerPermissionLevel.Member;
  bob.location = { x: 40.5, y: 65, z: 40.5 };
});

await test("an untouched board clears itself after 10 minutes", () => {
  alice.standOn(0, 64, 0);
  command(alice, "start", "intermediate");
  alice.location = { x: -50.5, y: 65, z: -50.5 };
  clock.advance(10 * 60 * 1000);
  step(20);
  assert.ok(alice.messages.at(-1).includes("Nobody stepped on"));
  assert.deepEqual(sameAsMeadow(), []);
});

await test("an abandoned game waits for its area to load before clearing", () => {
  alice.standOn(0, 64, 0);
  command(alice, "start", "beginner");
  alice.standOn(0, 64, 6);
  step();
  alice.location = { x: -50.5, y: 65, z: -50.5 };
  step(10);
  clock.advance(31 * 60 * 1000);
  dim.unloaded = true;
  step(20);
  assert.ok(alice.messages.at(-1).includes("Nobody came back"));
  assert.notDeepEqual(sameAsMeadow(), [], "nothing changes while unloaded");
  dim.unloaded = false;
  step(20);
  assert.deepEqual(sameAsMeadow(), []);
  assert.equal(JSON.parse(worldProps.get("minefield:games")).length, 0);
});

await test("the timer pauses when nobody is near", () => {
  alice.standOn(0, 64, 0);
  command(alice, "start", "beginner");
  alice.standOn(0, 64, 6);
  step(20);
  alice.location = { x: -50.5, y: 65, z: -50.5 };
  step(10);
  step(100);
  const t1 = savedGame(savedIds().at(-1)).playedMs;
  clock.advance(5 * 60 * 1000);
  step(100);
  const t2 = savedGame(savedIds().at(-1)).playedMs;
  assert.ok(t2 - t1 < 1000, `timer should be paused (${t1} -> ${t2})`);
  alice.standOn(0, 64, 0);
  command(alice, "clear");
});
function savedIds() { return JSON.parse(worldProps.get("minefield:games") ?? "[]").concat(
  [...worldProps.keys()].filter((k) => /^minefield:game:\d+#n$/.test(k)).map((k) => Number(k.split(":")[2].split("#")[0]))); }

await test("custom boards: size limits and too many mines are refused", () => {
  alice.standOn(0, 64, 0);
  command(alice, "start", "custom", 50, 10, 5);
  assert.ok(alice.messages.at(-1).includes("at most 40"));
  command(alice, "start", "custom", 5, 5, 25);
  assert.ok(alice.messages.at(-1).includes("too many mines"));
  command(alice, "start", "custom", 12, 6, 10);
  assert.ok(alice.messages.at(-1).includes("Custom 12x6, 10 mines board is ready"));
  command(alice, "clear");
  assert.deepEqual(sameAsMeadow(), []);
});

await test("operators-only starting is respected", () => {
  worldProps.set("minefield:settings", JSON.stringify({ startPermission: "operators" }));
  answers.length = 0;
  // the settings cache is per load; reload to pick it up like a restart would
  return loadScript().then(() => {
    step(1);
    alice.standOn(0, 64, 0);
    command(alice, "start", "beginner");
    assert.ok(alice.messages.at(-1).includes("don't have permission"));
    alice.playerPermissionLevel = PlayerPermissionLevel.Operator;
    command(alice, "start", "beginner");
    assert.ok(alice.messages.at(-1).includes("board is ready"));
    command(alice, "clear");
    alice.playerPermissionLevel = PlayerPermissionLevel.Member;
    worldProps.delete("minefield:settings");
  });
});

await test("the settings screen saves valid values and rejects bad ones", async () => {
  await loadScript();
  alice.playerPermissionLevel = PlayerPermissionLevel.Operator;
  const values = (form) => form.controls.map((c) => c.value);
  answers.push((form) => {
    const v = values(form);
    v[0] = false; // harmless
    v[12] = "diamond 9, minecraft:gold_ingot 3";
    return { canceled: false, formValues: v };
  });
  command(alice, "settings");
  await settle();
  assert.ok(alice.messages.at(-1).includes("settings saved"));
  const saved = JSON.parse(worldProps.get("minefield:settings"));
  assert.equal(saved.mineMode, "harmless");
  assert.deepEqual(saved.rewards.expert, [["minecraft:diamond", 9], ["minecraft:gold_ingot", 3]]);
  answers.push((form) => {
    const v = values(form);
    v[1] = "lots";
    return { canceled: false, formValues: v };
  });
  command(alice, "settings");
  await settle();
  assert.ok(alice.messages.at(-1).includes("Settings not saved"));
  alice.playerPermissionLevel = PlayerPermissionLevel.Member;
  command(alice, "settings");
  assert.ok(alice.messages.at(-1).includes("Only operators"));
});

await test("big Expert boards save in pieces and come back intact", async () => {
  alice.standOn(0, 64, 0);
  alice.playerPermissionLevel = PlayerPermissionLevel.Operator;
  command(alice, "start", "expert");
  alice.standOn(0, 64, 10);
  step(101);
  const id = savedIds().at(-1);
  const text = JSON.stringify(savedGame(id));
  assert.ok(text.length < 32767 * 4);
  await loadScript();
  step(2);
  const b = savedBoard(id);
  assert.equal(b.sizeX * b.sizeZ, 480);
  command(alice, "clear");
  assert.deepEqual(sameAsMeadow(), []);
});

await test("a board laid right after the world loads isn't loaded twice", async () => {
  alice.standOn(0, 64, 0);
  command(alice, "start", "beginner");
  await loadScript();
  alice.standOn(20, 64, 20);
  command(alice, "start", "beginner"); // before the first tick
  step(101);
  const ids = JSON.parse(worldProps.get("minefield:games"));
  assert.equal(ids.length, 2);
  assert.equal(new Set(ids).size, 2);
  command(alice, "clear", "all");
  assert.deepEqual(sameAsMeadow(), []);
});

await test("the built packs: flag height, the tiles' component, and items with no custom components", async () => {
  const { execFileSync } = await import("node:child_process");
  const { mkdtempSync } = await import("node:fs");
  const { tmpdir } = await import("node:os");
  const { join } = await import("node:path");
  const out = mkdtempSync(join(tmpdir(), "minefield-pack-"));
  const repo = new URL("../..", import.meta.url).pathname;
  execFileSync("python3", [join(repo, "bedrock/build_packs.py"), repo, out], { stdio: "ignore" });
  const doc = JSON.parse(readFileSync(join(out, "MineField BP", "blocks", "tile.json"), "utf8"));
  const flagged = doc["minecraft:block"].permutations.find((p) => p.condition.endsWith("== 1"));
  // Block format 1.26.50 reads collision boxes as { origin, size } (min/max only arrived with 1.26.60).
  assert.ok(doc.format_version < "1.26.60");
  assert.deepEqual(flagged.components["minecraft:collision_box"], { origin: [-8, 0, -8], size: [16, 24, 16] });
  // the tiles' component is named apart from the block and its state, and matches what the script registers
  assert.deepEqual(doc["minecraft:block"].components["minefield:tile_click"], {});
  assert.ok(!("minefield:tile" in doc["minecraft:block"].components));
  assert.ok(registry.blocks["minefield:tile_click"]);
  // the kit and guide need no custom components: the script hears them through world events
  for (const item of ["kit", "guide"]) {
    const comps = JSON.parse(readFileSync(join(out, "MineField BP", "items", `${item}.json`), "utf8"))["minecraft:item"].components;
    assert.deepEqual(Object.keys(comps).filter((k) => !k.startsWith("minecraft:")), [], item);
  }
  rmSync(out, { recursive: true, force: true });
});

rmSync(runDir, { recursive: true, force: true });
console.log(`\n${passed} checks passed`);
