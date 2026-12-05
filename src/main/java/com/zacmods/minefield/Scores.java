package com.zacmods.minefield;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Best times per difficulty, saved inside the world folder as minefield_scores.json. */
public final class Scores {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Type TYPE = new TypeToken<LinkedHashMap<String, ArrayList<Entry>>>() {}.getType();
	public static final int KEEP = 10;

	public static final class Entry {
		public String players;
		public double seconds;
		public String date;
	}

	private final Path file;
	private Map<String, ArrayList<Entry>> data = new LinkedHashMap<>();

	public Scores(Path file) {
		this.file = file;
		if (Files.exists(file)) {
			try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
				Map<String, ArrayList<Entry>> loaded = GSON.fromJson(r, TYPE);
				if (loaded != null) data = loaded;
			} catch (Exception e) {
				MineField.LOGGER.error("Could not read {}", file, e);
			}
		}
	}

	public List<Entry> top(String difficulty) {
		return data.getOrDefault(difficulty, new ArrayList<>());
	}

	/** Records a time and returns its 1-based rank, or -1 if it didn't make the list. */
	public int submit(String difficulty, String players, double seconds) {
		ArrayList<Entry> list = data.computeIfAbsent(difficulty, k -> new ArrayList<>());
		Entry e = new Entry();
		e.players = players;
		e.seconds = Math.round(seconds * 10) / 10.0;
		e.date = LocalDate.now().toString();
		list.add(e);
		list.sort(Comparator.comparingDouble(x -> x.seconds));
		while (list.size() > KEEP) list.remove(list.size() - 1);
		int rank = list.indexOf(e);
		save();
		return rank < 0 ? -1 : rank + 1;
	}

	private void save() {
		try {
			Files.createDirectories(file.getParent());
			try (Writer w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
				GSON.toJson(data, TYPE, w);
			}
		} catch (Exception e) {
			MineField.LOGGER.error("Could not write {}", file, e);
		}
	}

	public static String formatTime(double seconds) {
		int whole = (int) seconds;
		int tenths = (int) Math.round((seconds - whole) * 10);
		if (tenths == 10) { whole++; tenths = 0; }
		return String.format("%d:%02d.%d", whole / 60, whole % 60, tenths);
	}
}
