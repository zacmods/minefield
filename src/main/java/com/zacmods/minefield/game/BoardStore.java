package com.zacmods.minefield.game;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.reflect.TypeToken;
import com.zacmods.minefield.MineField;
import com.mojang.serialization.JsonOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Saves boards (and the ground under them) to minefield_boards.json in the world folder. */
final class BoardStore {
	private static final Gson GSON = new GsonBuilder().create();
	private static final Type TYPE = new TypeToken<ArrayList<SavedGame>>() {}.getType();

	static final class SavedGame {
		String dimension;
		int minX, y, minZ;
		String difficulty;
		String creator;
		Map<String, String> participants;
		long createdMillis, endMillis, accumulatedMillis;
		Board.Saved board;
		/** Distinct original block states. */
		List<JsonElement> palette;
		/** One palette index per position, in ActiveGame.volumeOrder() order. */
		int[] original;
	}

	private BoardStore() {}

	static void save(Path file, List<ActiveGame> games) {
		long now = System.currentTimeMillis();
		List<SavedGame> out = new ArrayList<>();
		for (ActiveGame g : games) {
			try {
				SavedGame s = new SavedGame();
				s.dimension = g.level.dimension().identifier().toString();
				s.minX = g.minX;
				s.y = g.y;
				s.minZ = g.minZ;
				s.difficulty = g.difficulty.name();
				s.creator = g.creator.toString();
				s.participants = new LinkedHashMap<>();
				g.participants.forEach((k, v) -> s.participants.put(k.toString(), v));
				s.createdMillis = g.createdMillis;
				s.endMillis = g.endMillis;
				// A running timer is banked as paused time; it resumes when someone comes back.
				s.accumulatedMillis = g.accumulatedMillis + (g.timerRunning() ? now - g.runningSinceMillis : 0);
				s.board = g.board.save();
				s.palette = new ArrayList<>();
				s.original = new int[g.savedStates.size()];
				Map<BlockState, Integer> index = new HashMap<>();
				for (int i = 0; i < g.savedStates.size(); i++) {
					BlockState state = g.savedStates.get(i);
					Integer idx = index.get(state);
					if (idx == null) {
						idx = s.palette.size();
						index.put(state, idx);
						s.palette.add(BlockState.CODEC.encodeStart(JsonOps.INSTANCE, state).getOrThrow(IllegalStateException::new));
					}
					s.original[i] = idx;
				}
				out.add(s);
			} catch (Exception e) {
				MineField.LOGGER.error("Could not save a MineField board at {} {} {}", g.minX, g.y, g.minZ, e);
			}
		}
		try {
			Files.createDirectories(file.getParent());
			Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
			try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
				GSON.toJson(out, TYPE, w);
			}
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (Exception e) {
			MineField.LOGGER.error("Could not write {}", file, e);
		}
	}

	static List<ActiveGame> load(Path file, MinecraftServer server) {
		List<ActiveGame> games = new ArrayList<>();
		if (!Files.exists(file)) return games;
		List<SavedGame> in;
		try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			in = GSON.fromJson(r, TYPE);
		} catch (Exception e) {
			MineField.LOGGER.error("Could not read {}", file, e);
			return games;
		}
		if (in == null) return games;
		Map<String, ServerLevel> levels = new HashMap<>();
		for (ServerLevel level : server.getAllLevels()) levels.put(level.dimension().identifier().toString(), level);

		for (SavedGame s : in) {
			try {
				ServerLevel level = levels.get(s.dimension);
				if (level == null) {
					MineField.LOGGER.warn("Skipping a MineField board in missing dimension {}", s.dimension);
					continue;
				}
				Board board = Board.load(s.board, level.getRandom().nextLong());
				ActiveGame g = new ActiveGame(level, s.minX, s.y, s.minZ, board, Difficulty.valueOf(s.difficulty), UUID.fromString(s.creator));
				if (s.participants != null) s.participants.forEach((k, v) -> g.participants.put(UUID.fromString(k), v));
				g.createdMillis = s.createdMillis;
				g.endMillis = s.endMillis;
				g.accumulatedMillis = s.accumulatedMillis;
				List<BlockState> palette = new ArrayList<>();
				for (JsonElement el : s.palette) {
					palette.add(BlockState.CODEC.parse(JsonOps.INSTANCE, el).getOrThrow(IllegalStateException::new));
				}
				int expected = board.sizeX() * board.sizeZ() * (ActiveGame.HEADROOM + 1);
				if (s.original == null || s.original.length != expected) throw new IllegalStateException("original ground is incomplete");
				for (int idx : s.original) g.savedStates.add(palette.get(idx));
				games.add(g);
			} catch (Exception e) {
				MineField.LOGGER.error("Could not load a MineField board at {} {} {}", s.minX, s.y, s.minZ, e);
			}
		}
		return games;
	}
}
