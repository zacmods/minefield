// A small imitation of @minecraft/server, just enough to run MineField's scripts in Node.
// Blocks live in a map per dimension; world properties are kept in memory (and can be
// "reloaded" to test saving); events are plain lists of handlers the tests fire by hand.

export const GameMode = { Survival: "Survival", Creative: "Creative", Adventure: "Adventure", Spectator: "Spectator" };
export const PlayerPermissionLevel = { Visitor: 0, Member: 1, Operator: 2, Custom: 3 };
export const CommandPermissionLevel = { Any: 0, GameDirectors: 1, Admin: 2, Host: 3, Owner: 4 };
export const CustomCommandStatus = { Success: 0, Failure: 1 };
export const CustomCommandParamType = { Integer: "Integer", Enum: "Enum", String: "String" };

let now = 1_000_000;
export const clock = { advance(ms) { now += ms; } };
Date.now = () => now;

// ---- items
export class ItemStack {
  constructor(typeId, amount = 1) {
    if (!/^[a-z_]+:[a-z_0-9]+$/.test(typeId) || typeId.endsWith(":nope")) throw new Error(`unknown item ${typeId}`);
    this.typeId = typeId;
    this.amount = amount;
    this.maxAmount = typeId.startsWith("minefield:") ? 1 : 64;
  }
  get localizationKey() { return `item.${this.typeId.split(":")[1]}.name`; }
}

export class Container {
  constructor(size = 36) { this.size = size; this.slots = new Array(size).fill(undefined); }
  getItem(i) { return this.slots[i]; }
  setItem(i, s) { this.slots[i] = s; }
  addItem(s) {
    const i = this.slots.findIndex((x) => !x);
    if (i < 0) return s;
    this.slots[i] = s;
    return undefined;
  }
  count(typeId) { return this.slots.filter((s) => s?.typeId === typeId).reduce((n, s) => n + s.amount, 0); }
}

// ---- blocks
export class BlockPermutation {
  constructor(type, states = {}) { this.type = { id: type }; this._states = { ...states }; }
  static resolve(type, states = {}) {
    if (type.endsWith(":nope")) throw new Error(`unknown block ${type}`);
    return new BlockPermutation(type, states);
  }
  getAllStates() { return { ...this._states }; }
  getState(name) { return this._states[name]; }
  getItemStack(n = 1) { return new ItemStack(this.type.id, n); }
}

const AIR = "minecraft:air";
const LIQUIDS = new Set(["minecraft:water", "minecraft:lava"]);

export class Dimension {
  constructor(id) {
    this.id = id;
    this.blocks = new Map(); // "x,y,z" -> { perm, waterlogged }
    this.unloaded = false; // pretend the whole area is unloaded
    this.heightRange = { min: -64, max: 320 };
    this.sounds = [];
    this.particles = [];
    this.explosions = [];
    this.commands = [];
    this.items = [];
    this.tags = new Map(); // block type -> tags
  }
  key(l) { return `${Math.floor(l.x)},${Math.floor(l.y)},${Math.floor(l.z)}`; }
  set(l, type, states = {}) { this.blocks.set(this.key(l), { perm: new BlockPermutation(type, states), waterlogged: false }); }
  typeAt(l) { return this.blocks.get(this.key(l))?.perm.type.id ?? AIR; }
  stateAt(l, name) { return this.blocks.get(this.key(l))?.perm.getState(name); }
  getBlock(l) {
    if (this.unloaded) return undefined;
    return new Block(this, { x: Math.floor(l.x), y: Math.floor(l.y), z: Math.floor(l.z) });
  }
  isChunkLoaded() { return !this.unloaded; }
  getPlayers() { return players.filter((p) => p.dimension === this); }
  playSound(id, location, opts) { this.sounds.push({ id, location, opts }); }
  spawnParticle(id, location) { this.particles.push({ id, location }); }
  createExplosion(location, power, opts) { this.explosions.push({ location, power, opts }); return true; }
  spawnItem(stack, location) { this.items.push({ stack, location }); }
  runCommand(cmd) {
    this.commands.push(cmd);
    const m = /^setblock (-?\d+) (-?\d+) (-?\d+) air destroy$/.exec(cmd);
    if (m) {
      const l = { x: +m[1], y: +m[2], z: +m[3] };
      const type = this.typeAt(l);
      if (type !== AIR) this.items.push({ stack: new ItemStack(type, 1), location: l });
      this.blocks.delete(this.key(l));
    }
    return { successCount: 1 };
  }
}

export class Block {
  constructor(dim, loc) {
    this.dimension = dim;
    this.x = loc.x; this.y = loc.y; this.z = loc.z;
    this.location = loc;
  }
  get _data() { return this.dimension.blocks.get(this.dimension.key(this)); }
  get typeId() { return this._data?.perm.type.id ?? AIR; }
  get permutation() { return this._data?.perm ?? new BlockPermutation(AIR); }
  get isAir() { return this.typeId === AIR; }
  get isLiquid() { return LIQUIDS.has(this.typeId); }
  get isWaterlogged() { return !!this._data?.waterlogged; }
  setWaterlogged(v) { if (this._data) this._data.waterlogged = v; }
  setPermutation(p) {
    if (p.type.id === AIR) this.dimension.blocks.delete(this.dimension.key(this));
    else this.dimension.blocks.set(this.dimension.key(this), { perm: p, waterlogged: false });
  }
  hasTag(t) { return (this.dimension.tags.get(this.typeId) ?? []).includes(t); }
  getComponent(id) {
    if (id === "minecraft:inventory" && this.typeId === "minecraft:chest") return { container: new Container(27) };
    return undefined;
  }
}

// ---- entities
export class Entity {
  constructor(typeId, opts = {}) { this.typeId = typeId; this.id = opts.id ?? String(Math.random()); this.isValid = true; }
}

export const players = [];

export class Player extends Entity {
  constructor(name, dim) {
    super("minecraft:player", { id: `id-${name}` });
    this.name = name;
    this.dimension = dim;
    this.location = { x: 0.5, y: 65, z: 0.5 };
    this.yaw = 0; // 0 = facing south (+z)
    this.isOnGround = true;
    this.isSneaking = false;
    this.mode = GameMode.Survival;
    this.playerPermissionLevel = PlayerPermissionLevel.Member;
    this.messages = [];
    this.actionBar = [];
    this.props = new Map();
    this.container = new Container();
    this.health = 20;
    this.onScreenDisplay = { setActionBar: (t) => this.actionBar.push(t) };
    players.push(this);
  }
  getRotation() { return { x: 0, y: this.yaw }; }
  getGameMode() { return this.mode; }
  getComponent(id) {
    if (id === "minecraft:inventory") return { container: this.container };
    if (id === "minecraft:health") return { currentValue: this.health };
    return undefined;
  }
  getDynamicProperty(k) { return this.props.get(k); }
  setDynamicProperty(k, v) { this.props.set(k, v); }
  sendMessage(m) { this.messages.push(typeof m === "string" ? m : JSON.stringify(m)); }
  teleport(l) { this.location = { ...l }; }
  /** Stand on top of the block at (x, y, z). */
  standOn(x, y, z) { this.location = { x: x + 0.5, y: y + 1, z: z + 0.5 }; }
}

// ---- world and events
function signal() {
  const handlers = [];
  return { subscribe: (h) => { handlers.push(h); return h; }, fire: (e) => handlers.forEach((h) => h(e)), handlers };
}

export const dimensions = { "minecraft:overworld": new Dimension("minecraft:overworld") };
export const worldProps = new Map();

export const world = {
  afterEvents: { playerPlaceBlock: signal(), playerLeave: signal() },
  beforeEvents: { playerBreakBlock: signal(), playerInteractWithBlock: signal(), itemUse: signal() },
  getAllPlayers: () => players,
  getDimension: (id) => dimensions[id],
  getDynamicProperty: (k) => worldProps.get(k),
  setDynamicProperty: (k, v) => {
    if (typeof v === "string" && v.length > 32767) throw new Error(`property ${k} too long (${v.length})`);
    if (v === undefined) worldProps.delete(k); else worldProps.set(k, v);
  },
};

const queue = [];
export const intervals = [];
export const registry = { blocks: {}, items: {}, commands: {}, enums: {} };

export const system = {
  runInterval: (fn) => { intervals.push(fn); return intervals.length; },
  run: (fn) => { queue.push(fn); return queue.length; },
  runTimeout: (fn) => { queue.push(fn); return queue.length; },
  beforeEvents: { startup: signal(), shutdown: signal() },
};

/** Fires the startup event so the script registers its components and commands. */
export function startup() {
  system.beforeEvents.startup.fire({
    blockComponentRegistry: { registerCustomComponent: (n, c) => { registry.blocks[n] = c; } },
    itemComponentRegistry: { registerCustomComponent: (n, c) => { registry.items[n] = c; } },
    customCommandRegistry: {
      registerEnum: (n, v) => { registry.enums[n] = v; },
      registerCommand: (def, fn) => { registry.commands[def.name] = { def, fn }; },
    },
  });
}

/** Runs n game ticks (queued system.run callbacks first, then the interval). Each tick is 50 ms. */
export function step(n = 1) {
  for (let i = 0; i < n; i++) {
    while (queue.length) queue.shift()();
    intervals.forEach((fn) => fn());
    clock.advance(50);
  }
}
export function flush() { while (queue.length) queue.shift()(); }
