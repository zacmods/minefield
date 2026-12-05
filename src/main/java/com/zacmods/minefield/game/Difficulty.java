package com.zacmods.minefield.game;

import java.util.Locale;

public enum Difficulty {
	BEGINNER("Beginner", 9, 9, 10),
	INTERMEDIATE("Intermediate", 16, 16, 40),
	EXPERT("Expert", 30, 16, 99),
	CUSTOM("Custom", 0, 0, 0);

	public final String displayName;
	/** Width runs side to side in front of the player, depth runs away from them. */
	public final int width, depth, mines;

	Difficulty(String displayName, int width, int depth, int mines) {
		this.displayName = displayName;
		this.width = width;
		this.depth = depth;
		this.mines = mines;
	}

	public String key() {
		return name().toLowerCase(Locale.ROOT);
	}

	public Difficulty nextPreset() {
		return switch (this) {
			case BEGINNER -> INTERMEDIATE;
			case INTERMEDIATE -> EXPERT;
			default -> BEGINNER;
		};
	}

	public static Difficulty byKey(String key) {
		for (Difficulty d : values()) if (d.key().equalsIgnoreCase(key)) return d;
		return null;
	}
}
