package com.stepsweeper.game;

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

	/** What was there before, so it can be put back. */
	final List<BlockPos> savedPositions = new ArrayList<>();
	final List<BlockState> savedStates = new ArrayList<>();

	long startMillis = -1;
	long endMillis = -1;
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

	public double elapsedSeconds() {
		if (startMillis < 0) return 0;
		long end = endMillis >= 0 ? endMillis : System.currentTimeMillis();
		return (end - startMillis) / 1000.0;
	}

	public String label() {
		if (difficulty == Difficulty.CUSTOM) {
			return "Custom " + board.sizeX() + "x" + board.sizeZ() + ", " + board.mineCount() + " mines";
		}
		return difficulty.displayName;
	}
}
