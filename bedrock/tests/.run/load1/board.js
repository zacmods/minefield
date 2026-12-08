// MineField puzzle rules, with no Minecraft code in them (a direct port of the Java version's Board).
// Coordinates are (x, z) grid cells, 0-based.

/** Visual tile values. They match the "minefield:tile" block state. */
export const COVERED = 0;
export const FLAGGED = 1;
export const OPEN_0 = 2; // OPEN_0 + n for n = 0..8
export const MINE = 11;
export const EXPLODED = 12;
export const WRONG_FLAG = 13;

export const READY = "READY";
export const PLAYING = "PLAYING";
export const WON = "WON";
export const LOST = "LOST";

function newResult() {
  return { changed: [], hitMine: false, mineX: -1, mineZ: -1, won: false };
}

export function nothingHappened(r) {
  return r.changed.length === 0 && !r.hitMine && !r.won;
}

export class Board {
  /** `random` returns a number in [0, 1); tests pass their own. */
  constructor(sizeX, sizeZ, mineCount, random = Math.random) {
    if (sizeX < 2 || sizeZ < 2) throw new Error("Board must be at least 2x2");
    if (mineCount < 1 || mineCount > sizeX * sizeZ - 1) throw new Error("Bad mine count");
    this.sizeX = sizeX;
    this.sizeZ = sizeZ;
    this.mineCount = mineCount;
    const n = sizeX * sizeZ;
    this.mines = new Array(n).fill(false);
    this.open = new Array(n).fill(false);
    this.flagged = new Array(n).fill(false);
    this.visual = new Array(n).fill(COVERED);
    this.random = random;
    this.status = READY;
    this.openCount = 0;
    this.flagCount = 0;
  }

  isOver() {
    return this.status === WON || this.status === LOST;
  }
  inBounds(x, z) {
    return x >= 0 && z >= 0 && x < this.sizeX && z < this.sizeZ;
  }
  idx(x, z) {
    return z * this.sizeX + x;
  }
  visualAt(x, z) {
    return this.visual[this.idx(x, z)];
  }
  isOpen(x, z) {
    return this.open[this.idx(x, z)];
  }
  isFlagged(x, z) {
    return this.flagged[this.idx(x, z)];
  }
  isMine(x, z) {
    return this.mines[this.idx(x, z)];
  }

  /** Places mines, keeping the first step (and its neighbours, when there is room) safe. */
  layMines(safeX, safeZ) {
    const n = this.sizeX * this.sizeZ;
    const keepClear = new Array(n).fill(false);
    const bigSafeZone = n - 9 >= this.mineCount;
    for (let dz = -1; dz <= 1; dz++) {
      for (let dx = -1; dx <= 1; dx++) {
        const x = safeX + dx;
        const z = safeZ + dz;
        if (!this.inBounds(x, z)) continue;
        if (bigSafeZone || (dx === 0 && dz === 0)) keepClear[this.idx(x, z)] = true;
      }
    }
    const candidates = [];
    for (let i = 0; i < n; i++) if (!keepClear[i]) candidates.push(i);
    // Partial Fisher-Yates shuffle.
    for (let i = 0; i < this.mineCount; i++) {
      const j = i + Math.floor(this.random() * (candidates.length - i));
      [candidates[i], candidates[j]] = [candidates[j], candidates[i]];
      this.mines[candidates[i]] = true;
    }
  }

  adjacentMines(x, z) {
    return this.countAround(x, z, this.mines);
  }

  countAround(x, z, grid) {
    let count = 0;
    for (let dz = -1; dz <= 1; dz++) {
      for (let dx = -1; dx <= 1; dx++) {
        if ((dx !== 0 || dz !== 0) && this.inBounds(x + dx, z + dz) && grid[this.idx(x + dx, z + dz)]) count++;
      }
    }
    return count;
  }

  setVisual(x, z, value, r) {
    const i = this.idx(x, z);
    if (this.visual[i] !== value) {
      this.visual[i] = value;
      r.changed.push([x, z]);
    }
  }

  /** A player stepped on (x, z). */
  reveal(x, z) {
    const r = newResult();
    if (this.isOver() || !this.inBounds(x, z)) return r;
    const i = this.idx(x, z);
    if (this.open[i] || this.flagged[i]) return r;
    if (this.status === READY) {
      this.layMines(x, z);
      this.status = PLAYING;
    }
    if (this.mines[i]) {
      this.lose(x, z, r);
      return r;
    }
    this.floodOpen(x, z, r);
    this.checkWin(r);
    return r;
  }

  floodOpen(startX, startZ, r) {
    const queue = [[startX, startZ]];
    while (queue.length) {
      const [cx, cz] = queue.shift();
      const i = this.idx(cx, cz);
      if (this.open[i] || this.flagged[i] || this.mines[i]) continue;
      this.open[i] = true;
      this.openCount++;
      const n = this.adjacentMines(cx, cz);
      this.setVisual(cx, cz, OPEN_0 + n, r);
      if (n === 0) {
        for (let dz = -1; dz <= 1; dz++) {
          for (let dx = -1; dx <= 1; dx++) {
            const nx = cx + dx;
            const nz = cz + dz;
            if ((dx !== 0 || dz !== 0) && this.inBounds(nx, nz) && !this.open[this.idx(nx, nz)]) queue.push([nx, nz]);
          }
        }
      }
    }
  }

  /** Toggles a flag on a covered tile. */
  toggleFlag(x, z) {
    const r = newResult();
    if (this.isOver() || !this.inBounds(x, z)) return r;
    const i = this.idx(x, z);
    if (this.open[i]) return r;
    this.flagged[i] = !this.flagged[i];
    this.flagCount += this.flagged[i] ? 1 : -1;
    this.setVisual(x, z, this.flagged[i] ? FLAGGED : COVERED, r);
    return r;
  }

  /** "Chording": on an open number whose flags are all placed, opens every other neighbour. */
  chord(x, z) {
    const r = newResult();
    if (this.status !== PLAYING || !this.inBounds(x, z) || !this.open[this.idx(x, z)]) return r;
    const n = this.adjacentMines(x, z);
    if (n === 0 || this.countAround(x, z, this.flagged) !== n) return r;
    for (let dz = -1; dz <= 1; dz++) {
      for (let dx = -1; dx <= 1; dx++) {
        const nx = x + dx;
        const nz = z + dz;
        if ((dx === 0 && dz === 0) || !this.inBounds(nx, nz)) continue;
        const i = this.idx(nx, nz);
        if (this.open[i] || this.flagged[i]) continue;
        if (this.mines[i]) {
          this.lose(nx, nz, r);
          return r;
        }
        this.floodOpen(nx, nz, r);
      }
    }
    this.checkWin(r);
    return r;
  }

  lose(x, z, r) {
    this.status = LOST;
    r.hitMine = true;
    r.mineX = x;
    r.mineZ = z;
    for (let zz = 0; zz < this.sizeZ; zz++) {
      for (let xx = 0; xx < this.sizeX; xx++) {
        const i = this.idx(xx, zz);
        if (xx === x && zz === z) this.setVisual(xx, zz, EXPLODED, r);
        else if (this.mines[i] && !this.flagged[i]) this.setVisual(xx, zz, MINE, r);
        else if (!this.mines[i] && this.flagged[i]) this.setVisual(xx, zz, WRONG_FLAG, r);
      }
    }
  }

  checkWin(r) {
    if (this.status === PLAYING && this.openCount === this.sizeX * this.sizeZ - this.mineCount) {
      this.status = WON;
      r.won = true;
      for (let zz = 0; zz < this.sizeZ; zz++) {
        for (let xx = 0; xx < this.sizeX; xx++) {
          const i = this.idx(xx, zz);
          if (this.mines[i] && !this.flagged[i]) {
            this.flagged[i] = true;
            this.flagCount++;
            this.setVisual(xx, zz, FLAGGED, r);
          }
        }
      }
    }
  }

  // ------------------------------------------------------------------ saving

  save() {
    const bits = (a) => a.map((v) => (v ? "1" : "0")).join("");
    return {
      sizeX: this.sizeX,
      sizeZ: this.sizeZ,
      mines: this.mineCount,
      status: this.status,
      mineBits: bits(this.mines),
      openBits: bits(this.open),
      flagBits: bits(this.flagged),
      visual: this.visual.map((v) => v.toString(16)).join(""),
    };
  }

  static load(s) {
    const b = new Board(s.sizeX, s.sizeZ, s.mines);
    const n = s.sizeX * s.sizeZ;
    const unbits = (str, into) => {
      if (typeof str !== "string" || str.length !== n) throw new Error("Saved board is damaged");
      for (let i = 0; i < n; i++) into[i] = str.charAt(i) === "1";
    };
    if (typeof s.visual !== "string" || s.visual.length !== n) throw new Error("Saved board is damaged");
    b.status = s.status;
    unbits(s.mineBits, b.mines);
    unbits(s.openBits, b.open);
    unbits(s.flagBits, b.flagged);
    for (let i = 0; i < n; i++) {
      b.visual[i] = parseInt(s.visual.charAt(i), 16);
      if (b.open[i]) b.openCount++;
      if (b.flagged[i]) b.flagCount++;
    }
    return b;
  }
}
