package com.zacmods.minefield.game;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** One board that exists in a world right now. */
public final class ActiveGame {
	/** Air cleared above the tiles, so the board is walkable. */
	public static final int HEADROOM = 3;

	public final ServerLevel level;
	public final int minX, y, minZ;
	public final Board board;
	public final Difficulty difficulty;
	public final UUID creator;
	public final Map<UUID, String> participants = new LinkedHashMap<>();

	/** What was there before, in volumeOrder() order, so it can be put back. */
	final List<BlockState> savedStates = new ArrayList<>();

	/** Wall-clock time the board was laid. */
	long createdMillis;
	/** Last time a player was near the board (not saved: a restart counts as a visit). */
	long lastVisitedMillis = System.currentTimeMillis();
	/** Wall-clock time the game ended, or -1. */
	long endMillis = -1;
	/** Play time banked while the timer was paused. */
	long accumulatedMillis;
	/** When the timer last resumed, or -1 while paused. */
	long runningSinceMillis = -1;
	boolean cleanupWarned;

	ActiveGame(ServerLevel level, int minX, int y, int minZ, Board board, Difficulty difficulty, UUID creator) {
		this.level = level;
		this.minX = minX;
		this.y = y;
		this.minZ = minZ;
		this.board = board;
		this.difficulty = difficulty;
		this.creator = creator;
	}

	public int maxX() { return minX + board.sizeX() - 1; }
	public int maxZ() { return minZ + board.sizeZ() - 1; }

	/** Every block position the board occupies (tiles plus headroom), in a fixed order. */
	public List<BlockPos> volumeOrder() {
		List<BlockPos> list = new ArrayList<>(board.sizeX() * board.sizeZ() * (HEADROOM + 1));
		for (int x = minX; x <= maxX(); x++)
			for (int z = minZ; z <= maxZ(); z++)
				for (int dy = 0; dy <= HEADROOM; dy++)
					list.add(new BlockPos(x, y + dy, z));
		return list;
	}

	/** True if pos is one of this board's tiles. */
	public boolean isTile(ServerLevel lvl, BlockPos pos) {
		return lvl == level && pos.getY() == y && pos.getX() >= minX && pos.getX() <= maxX() && pos.getZ() >= minZ && pos.getZ() <= maxZ();
	}

	/** True if pos is in the cleared air directly above the board. */
	public boolean isAboveBoard(ServerLevel lvl, BlockPos pos) {
		return lvl == level && pos.getY() > y && pos.getY() <= y + HEADROOM
				&& pos.getX() >= minX && pos.getX() <= maxX() && pos.getZ() >= minZ && pos.getZ() <= maxZ();
	}

	/** True if the horizontal rectangles of the two boards come within `gap` blocks of each other. */
	public boolean overlaps(ServerLevel lvl, int oMinX, int oMinZ, int oMaxX, int oMaxZ, int gap) {
		return lvl == level && oMinX <= maxX() + gap && oMaxX >= minX - gap && oMinZ <= maxZ() + gap && oMaxZ >= minZ - gap;
	}

	public boolean isNear(ServerLevel lvl, double px, double py, double pz, double margin) {
		return lvl == level && px >= minX - margin && px <= maxX() + 1 + margin
				&& pz >= minZ - margin && pz <= maxZ() + 1 + margin && py >= y - 8 && py <= y + 16;
	}

	// ------------------------------------------------------------------ timer

	public boolean timerRunning() { return runningSinceMillis >= 0; }

	void resumeTimer(long now) {
		if (runningSinceMillis < 0) runningSinceMillis = now;
	}

	void pauseTimer(long now) {
		if (runningSinceMillis >= 0) {
			accumulatedMillis += now - runningSinceMillis;
			runningSinceMillis = -1;
		}
	}

	public double elapsedSeconds() {
		long ms = accumulatedMillis;
		if (runningSinceMillis >= 0) ms += System.currentTimeMillis() - runningSinceMillis;
		return ms / 1000.0;
	}

	public String label() {
		if (difficulty == Difficulty.CUSTOM) {
			return "Custom " + board.sizeX() + "x" + board.sizeZ() + ", " + board.mineCount() + " mines";
		}
		return difficulty.displayName;
	}
}
