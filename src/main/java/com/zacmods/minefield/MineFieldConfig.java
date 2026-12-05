package com.zacmods.minefield;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Settings, saved as config/minefield.json. Edit the file and run /minefield reload.
 */
public final class MineFieldConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private static final int CURRENT_VERSION = 2;

	/** Used to update old config files. Don't change this by hand. */
	public int configVersion;

	public static final class Reward {
		public String item;
		public int count;

		public Reward() {}

		public Reward(String item, int count) {
			this.item = item;
			this.count = count;
		}
	}

	/** "explosion" = a real blast that hurts nearby players (never breaks blocks); "harmless" = boom effects only. */
	public String mineMode = "explosion";
	/** Strength of the blast in "explosion" mode. TNT is 4.0. Around 1.0 hurts but rarely kills a healthy player. */
	public float explosionPower = 1.0F;
	/** How many tiles away you can plant a flag from. 0 = any tile you can reach (normal Minecraft reach, about 4 blocks). */
	public int flagReach = 0;
	/** Seconds after a game ends before the board disappears and the ground is put back. 0 = only on /minefield clear. */
	public int cleanupDelaySeconds = 60;
	/** Minutes before a board nobody has stepped on is cleared away. 0 = never. */
	public int untouchedBoardMinutes = 10;
	/** Minutes a game in progress can be left with nobody near it before it is cleared away. 0 = never. */
	public int abandonedGameMinutes = 30;
	/** Permission level needed to start a game: 0 = everyone, 2 = operators. */
	public int startPermissionLevel = 0;
	/** Largest side length allowed for /minefield start custom. */
	public int maxCustomSize = 40;
	/** On a loss, mark flags that were on safe tiles with a red X. */
	public boolean showWrongFlags = true;
	/** Give the reward to every player who took part, not just the one who made the final step. */
	public boolean rewardAllParticipants = true;
	/** Items given for winning, by difficulty (beginner, intermediate, expert, custom). */
	public Map<String, List<Reward>> rewards = defaultRewards();

	private static Map<String, List<Reward>> defaultRewards() {
		Map<String, List<Reward>> m = new LinkedHashMap<>();
		m.put("beginner", new ArrayList<>(List.of(new Reward("minecraft:emerald", 2))));
		m.put("intermediate", new ArrayList<>(List.of(new Reward("minecraft:diamond", 2), new Reward("minecraft:emerald", 4))));
		m.put("expert", new ArrayList<>(List.of(new Reward("minecraft:diamond", 6), new Reward("minecraft:emerald", 12))));
		m.put("custom", new ArrayList<>(List.of(new Reward("minecraft:emerald", 1))));
		return m;
	}

	public boolean harmless() {
		return "harmless".equalsIgnoreCase(mineMode);
	}

	private static Path path() {
		return FabricLoader.getInstance().getConfigDir().resolve("minefield.json");
	}

	public static MineFieldConfig load() {
		Path p = path();
		MineFieldConfig cfg = null;
		if (Files.exists(p)) {
			try (Reader r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
				cfg = GSON.fromJson(r, MineFieldConfig.class);
			} catch (Exception e) {
				MineField.LOGGER.error("Could not read {}, using defaults", p, e);
			}
		}
		if (cfg == null) cfg = new MineFieldConfig();
		if (cfg.rewards == null) cfg.rewards = defaultRewards();
		// Version 1 files saved flagReach = 1 (adjacent only) as the default; move them to the new default.
		if (cfg.configVersion < 2 && cfg.flagReach == 1) cfg.flagReach = 0;
		cfg.configVersion = CURRENT_VERSION;
		cfg.flagReach = Math.max(0, cfg.flagReach);
		cfg.untouchedBoardMinutes = Math.max(0, cfg.untouchedBoardMinutes);
		cfg.abandonedGameMinutes = Math.max(0, cfg.abandonedGameMinutes);
		cfg.maxCustomSize = Math.max(4, Math.min(100, cfg.maxCustomSize));
		cfg.startPermissionLevel = Math.max(0, Math.min(4, cfg.startPermissionLevel));
		cfg.save();
		return cfg;
	}

	public void save() {
		Path p = path();
		try {
			Files.createDirectories(p.getParent());
			try (Writer w = Files.newBufferedWriter(p, StandardCharsets.UTF_8)) {
				GSON.toJson(this, w);
			}
		} catch (Exception e) {
			MineField.LOGGER.error("Could not write {}", p, e);
		}
	}
}
