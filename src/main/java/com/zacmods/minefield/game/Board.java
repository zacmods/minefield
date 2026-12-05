package com.zacmods.minefield.game;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Pure mine-sweeping puzzle rules with no Minecraft code in it, so it can be tested on its own.
 * Coordinates are (x, z) grid cells, 0-based.
 */
public final class Board {
	/** Visual tile values; these match the block state property in TileBlock. */
	public static final int COVERED = 0;
	public static final int FLAGGED = 1;
	public static final int OPEN_0 = 2; // OPEN_0 + n for n = 0..8
	public static final int MINE = 11;
	public static final int EXPLODED = 12;
	public static final int WRONG_FLAG = 13;
	public static final int MAX_VALUE = 13;

	public enum Status { READY, PLAYING, WON, LOST }

	/** Outcome of one player action. */
	public static final class Result {
		/** Cells whose visual value changed, as {x, z} pairs. */
		public final List<int[]> changed = new ArrayList<>();
		public boolean hitMine;
		public int mineX = -1, mineZ = -1;
		public boolean won;
		public boolean nothingHappened() { return changed.isEmpty() && !hitMine && !won; }
	}

	private final int sizeX, sizeZ, mineCount;
	private final boolean[] mines;
	private final boolean[] open;
	private final boolean[] flagged;
	private final int[] visual;
	private final Random random;
	private Status status = Status.READY;
	private int openCount;
	private int flagCount;

	public Board(int sizeX, int sizeZ, int mineCount, long seed) {
		if (sizeX < 2 || sizeZ < 2) throw new IllegalArgumentException("Board must be at least 2x2");
		if (mineCount < 1 || mineCount > sizeX * sizeZ - 1) throw new IllegalArgumentException("Bad mine count");
		this.sizeX = sizeX;
		this.sizeZ = sizeZ;
		this.mineCount = mineCount;
		int n = sizeX * sizeZ;
		this.mines = new boolean[n];
		this.open = new boolean[n];
		this.flagged = new boolean[n];
		this.visual = new int[n];
		this.random = new Random(seed);
	}

	public int sizeX() { return sizeX; }
	public int sizeZ() { return sizeZ; }
	public int mineCount() { return mineCount; }
	public int flagCount() { return flagCount; }
	public Status status() { return status; }
	public boolean isOver() { return status == Status.WON || status == Status.LOST; }
	public boolean inBounds(int x, int z) { return x >= 0 && z >= 0 && x < sizeX && z < sizeZ; }
	public int visual(int x, int z) { return visual[idx(x, z)]; }
	public boolean isOpen(int x, int z) { return open[idx(x, z)]; }
	public boolean isFlagged(int x, int z) { return flagged[idx(x, z)]; }
	/** Only meaningful once the game has started (mines are placed on the first step). */
	public boolean isMine(int x, int z) { return mines[idx(x, z)]; }

	private int idx(int x, int z) { return z * sizeX + x; }

	/** Places mines, keeping the first step (and its neighbours, when there is room) safe. */
	private void layMines(int safeX, int safeZ) {
		int n = sizeX * sizeZ;
		boolean[] keepClear = new boolean[n];
		boolean bigSafeZone = n - 9 >= mineCount;
		for (int dz = -1; dz <= 1; dz++) {
			for (int dx = -1; dx <= 1; dx++) {
				int x = safeX + dx, z = safeZ + dz;
				if (!inBounds(x, z)) continue;
				if (bigSafeZone || (dx == 0 && dz == 0)) keepClear[idx(x, z)] = true;
			}
		}
		List<Integer> candidates = new ArrayList<>();
		for (int i = 0; i < n; i++) if (!keepClear[i]) candidates.add(i);
		// Partial Fisher-Yates shuffle.
		for (int i = 0; i < mineCount; i++) {
			int j = i + random.nextInt(candidates.size() - i);
			int tmp = candidates.get(i);
			candidates.set(i, candidates.get(j));
			candidates.set(j, tmp);
			mines[candidates.get(i)] = true;
		}
	}

	public int adjacentMines(int x, int z) {
		int count = 0;
		for (int dz = -1; dz <= 1; dz++)
			for (int dx = -1; dx <= 1; dx++)
				if ((dx != 0 || dz != 0) && inBounds(x + dx, z + dz) && mines[idx(x + dx, z + dz)]) count++;
		return count;
	}

	private int adjacentFlags(int x, int z) {
		int count = 0;
		for (int dz = -1; dz <= 1; dz++)
			for (int dx = -1; dx <= 1; dx++)
				if ((dx != 0 || dz != 0) && inBounds(x + dx, z + dz) && flagged[idx(x + dx, z + dz)]) count++;
		return count;
	}

	private void setVisual(int x, int z, int value, Result r) {
		int i = idx(x, z);
		if (visual[i] != value) {
			visual[i] = value;
			r.changed.add(new int[]{x, z});
		}
	}

	/** A player stepped on (x, z). */
	public Result reveal(int x, int z) {
		Result r = new Result();
		if (isOver() || !inBounds(x, z)) return r;
		int i = idx(x, z);
		if (open[i] || flagged[i]) return r;
		if (status == Status.READY) {
			layMines(x, z);
			status = Status.PLAYING;
		}
		if (mines[i]) {
			lose(x, z, r);
			return r;
		}
		floodOpen(x, z, r);
		checkWin(r);
		return r;
	}

	private void floodOpen(int startX, int startZ, Result r) {
		ArrayDeque<int[]> queue = new ArrayDeque<>();
		queue.add(new int[]{startX, startZ});
		while (!queue.isEmpty()) {
			int[] c = queue.poll();
			int i = idx(c[0], c[1]);
			if (open[i] || flagged[i] || mines[i]) continue;
			open[i] = true;
			openCount++;
			int n = adjacentMines(c[0], c[1]);
			setVisual(c[0], c[1], OPEN_0 + n, r);
			if (n == 0) {
				for (int dz = -1; dz <= 1; dz++)
					for (int dx = -1; dx <= 1; dx++) {
						int nx = c[0] + dx, nz = c[1] + dz;
						if ((dx != 0 || dz != 0) && inBounds(nx, nz) && !open[idx(nx, nz)]) queue.add(new int[]{nx, nz});
					}
			}
		}
	}

	/** Toggles a flag on a covered tile. */
	public Result toggleFlag(int x, int z) {
		Result r = new Result();
		if (isOver() || !inBounds(x, z)) return r;
		int i = idx(x, z);
		if (open[i]) return r;
		flagged[i] = !flagged[i];
		flagCount += flagged[i] ? 1 : -1;
		setVisual(x, z, flagged[i] ? FLAGGED : COVERED, r);
		return r;
	}

	/**
	 * "Chording": on an open number whose flags are all placed, opens every other neighbour.
	 * Can lose the game if a flag was wrong.
	 */
	public Result chord(int x, int z) {
		Result r = new Result();
		if (status != Status.PLAYING || !inBounds(x, z) || !open[idx(x, z)]) return r;
		int n = adjacentMines(x, z);
		if (n == 0 || adjacentFlags(x, z) != n) return r;
		for (int dz = -1; dz <= 1; dz++)
			for (int dx = -1; dx <= 1; dx++) {
				int nx = x + dx, nz = z + dz;
				if ((dx == 0 && dz == 0) || !inBounds(nx, nz)) continue;
				int i = idx(nx, nz);
				if (open[i] || flagged[i]) continue;
				if (mines[i]) {
					lose(nx, nz, r);
					return r;
				}
				floodOpen(nx, nz, r);
			}
		checkWin(r);
		return r;
	}

	private void lose(int x, int z, Result r) {
		status = Status.LOST;
		r.hitMine = true;
		r.mineX = x;
		r.mineZ = z;
		for (int zz = 0; zz < sizeZ; zz++)
			for (int xx = 0; xx < sizeX; xx++) {
				int i = idx(xx, zz);
				if (xx == x && zz == z) setVisual(xx, zz, EXPLODED, r);
				else if (mines[i] && !flagged[i]) setVisual(xx, zz, MINE, r);
				else if (!mines[i] && flagged[i]) setVisual(xx, zz, WRONG_FLAG, r);
			}
	}

	// ------------------------------------------------------------------ saving

	/** Plain data form of a board, for saving to JSON. */
	public static final class Saved {
		public int sizeX, sizeZ, mines;
		public String status;
		public String mineBits, openBits, flagBits;
		public int[] visual;
	}

	public Saved save() {
		Saved s = new Saved();
		s.sizeX = sizeX;
		s.sizeZ = sizeZ;
		s.mines = mineCount;
		s.status = status.name();
		s.mineBits = bits(mines);
		s.openBits = bits(open);
		s.flagBits = bits(flagged);
		s.visual = visual.clone();
		return s;
	}

	public static Board load(Saved s, long seed) {
		Board b = new Board(s.sizeX, s.sizeZ, s.mines, seed);
		int n = s.sizeX * s.sizeZ;
		if (s.visual == null || s.visual.length != n) throw new IllegalArgumentException("Saved board is damaged");
		b.status = Status.valueOf(s.status);
		unbits(s.mineBits, b.mines);
		unbits(s.openBits, b.open);
		unbits(s.flagBits, b.flagged);
		System.arraycopy(s.visual, 0, b.visual, 0, n);
		for (int i = 0; i < n; i++) {
			if (b.open[i]) b.openCount++;
			if (b.flagged[i]) b.flagCount++;
		}
		return b;
	}

	private static String bits(boolean[] a) {
		StringBuilder sb = new StringBuilder(a.length);
		for (boolean v : a) sb.append(v ? '1' : '0');
		return sb.toString();
	}

	private static void unbits(String s, boolean[] into) {
		if (s == null || s.length() != into.length) throw new IllegalArgumentException("Saved board is damaged");
		for (int i = 0; i < into.length; i++) into[i] = s.charAt(i) == '1';
	}

	private void checkWin(Result r) {
		if (status == Status.PLAYING && openCount == sizeX * sizeZ - mineCount) {
			status = Status.WON;
			r.won = true;
			for (int zz = 0; zz < sizeZ; zz++)
				for (int xx = 0; xx < sizeX; xx++) {
					int i = idx(xx, zz);
					if (mines[i] && !flagged[i]) {
						flagged[i] = true;
						flagCount++;
						setVisual(xx, zz, FLAGGED, r);
					}
				}
		}
	}
}
