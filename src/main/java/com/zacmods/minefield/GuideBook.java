package com.zacmods.minefield;

import com.zacmods.minefield.game.Difficulty;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WrittenBookContent;

import java.util.ArrayList;
import java.util.List;

/**
 * The MineField Guide: a written book whose best-times pages are rebuilt every time it's opened.
 */
public final class GuideBook {
	public static final String TITLE = "MineField Guide";
	public static final String AUTHOR = "MineField";
	private static final int TIMES_PER_PAGE = 5;

	private GuideBook() {}

	public static ItemStack create(ServerPlayer reader) {
		ItemStack stack = new ItemStack(Items.WRITTEN_BOOK);
		refresh(stack, reader);
		return stack;
	}

	public static boolean isGuide(ItemStack stack) {
		WrittenBookContent c = stack.get(DataComponents.WRITTEN_BOOK_CONTENT);
		return c != null && TITLE.equals(c.title().raw()) && AUTHOR.equals(c.author());
	}

	/** Rewrites the pages with the latest best times and settings, and gives the book its manual look. */
	public static void refresh(ItemStack stack, ServerPlayer reader) {
		stack.set(DataComponents.WRITTEN_BOOK_CONTENT, content(reader));
		// Our own manual texture instead of the vanilla book, and no enchanted shimmer.
		stack.set(DataComponents.ITEM_MODEL, MineField.id("guide"));
		stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, false);
	}

	private static WrittenBookContent content(ServerPlayer reader) {
		List<Filterable<Component>> pages = new ArrayList<>();
		for (Component page : pages(reader)) pages.add(Filterable.passThrough(page));
		// resolved = true: the text is final, the game doesn't need to fill anything in.
		return new WrittenBookContent(Filterable.passThrough(TITLE), AUTHOR, 0, pages, true);
	}

	private static List<Component> pages(ServerPlayer reader) {
		List<Component> pages = new ArrayList<>();

		pages.add(page("MineField",
				text("A mine-sweeping puzzle you play on foot.\n\n"
						+ "Right-click the ground with a MineField Kit to lay a board in front of you.\n\n"
						+ "Sneak + right-click with the kit to change difficulty.")));

		pages.add(page("Stepping",
				text("Walk onto a green tile to reveal it.\n\n"
						+ "A number shows how many mines touch that tile.\n\n"
						+ "Your first step is always safe. Empty areas open up by themselves.")));

		pages.add(page("Flags",
				text("Right-click any tile you can reach to plant or remove a flag. Nobody can walk onto a flag.\n\n"
						+ "Right-click a number when all its mines are flagged to open the rest around it.")));

		pages.add(page("Difficulties",
				text("Beginner\n").withStyle(ChatFormatting.BOLD),
				text("9x9, 10 mines\n\n"),
				text("Intermediate\n").withStyle(ChatFormatting.BOLD),
				text("16x16, 40 mines\n\n"),
				text("Expert\n").withStyle(ChatFormatting.BOLD),
				text("30x16, 99 mines")));

		int untouched = MineField.config() != null ? MineField.config().untouchedBoardMinutes : 10;
		pages.add(page("Good to know",
				text("Boards are saved with the world.\n\n"
						+ "The timer pauses when nobody is near the board.\n\n"
						+ (untouched > 0 ? "A board nobody steps on clears after " + untouched + " minutes.\n\n" : "")
						+ "Best times are shared by everyone in this world.")));

		for (Difficulty d : new Difficulty[]{Difficulty.BEGINNER, Difficulty.INTERMEDIATE, Difficulty.EXPERT}) {
			pages.add(timesPage(d));
		}

		pages.add(settingsPage(reader));

		pages.add(page("Shortcuts",
				link("Best times in chat", "/minefield scores"), text("\n\n"),
				link("Start Beginner", "/minefield start beginner"), text("\n"),
				link("Start Intermediate", "/minefield start intermediate"), text("\n"),
				link("Start Expert", "/minefield start expert"), text("\n\n"),
				link("Clear nearest board", "/minefield clear")));
		return pages;
	}

	private static Component settingsPage(ServerPlayer reader) {
		boolean on = MineField.config() == null || !MineField.config().harmless();
		List<Component> parts = new ArrayList<>();
		parts.add(text("Mine blasts hurt players:\n"));
		parts.add(text(on ? "ON\n\n" : "OFF\n\n").withStyle(on ? ChatFormatting.DARK_RED : ChatFormatting.DARK_GREEN, ChatFormatting.BOLD));
		if (MineField.canChangeSettings(reader)) {
			parts.add(on ? link("Turn blasts OFF", "/minefield explosions off") : link("Turn blasts ON", "/minefield explosions on"));
			parts.add(text("\n\nWith blasts off, a mine still goes boom and ends the game, but nobody gets hurt.\n\nReopen the book to see the change.")
					.withStyle(ChatFormatting.DARK_GRAY));
		} else {
			parts.add(text("Only the world's owner or a server operator can change this.").withStyle(ChatFormatting.DARK_GRAY));
		}
		return page("Settings", parts.toArray(new Component[0]));
	}

	private static Component timesPage(Difficulty d) {
		List<Component> parts = new ArrayList<>();
		parts.add(text("Best times\n\n").withStyle(ChatFormatting.DARK_GRAY));
		List<Scores.Entry> top = MineField.scores() != null ? MineField.scores().top(d.key()) : List.of();
		if (top.isEmpty()) {
			parts.add(text("No wins yet.\nBe the first!\n").withStyle(ChatFormatting.GRAY));
		} else {
			for (int i = 0; i < Math.min(TIMES_PER_PAGE, top.size()); i++) {
				Scores.Entry e = top.get(i);
				parts.add(text((i + 1) + ". " + Scores.formatTime(e.seconds) + "\n").withStyle(ChatFormatting.BOLD));
				parts.add(text("   " + shorten(e.players, 16) + "\n").withStyle(ChatFormatting.DARK_GRAY));
			}
		}
		parts.add(text("\n"));
		parts.add(link("Top 10 in chat", "/minefield scores " + d.key()));
		return page(d.displayName, parts.toArray(new Component[0]));
	}

	private static String shorten(String s, int max) {
		if (s == null) return "";
		return s.length() <= max ? s : s.substring(0, max - 1) + "…";
	}

	private static MutableComponent text(String s) {
		return Component.literal(s);
	}

	private static Component page(String heading, Component... body) {
		MutableComponent page = Component.empty();
		page.append(Component.literal(heading + "\n\n").withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD));
		for (Component c : body) page.append(c);
		return page;
	}

	private static Component link(String label, String command) {
		return Component.literal("▶ " + label).withStyle(style -> style
				.withColor(ChatFormatting.DARK_BLUE)
				.withUnderlined(true)
				.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command))
				.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("Click to run " + command))));
	}
}
