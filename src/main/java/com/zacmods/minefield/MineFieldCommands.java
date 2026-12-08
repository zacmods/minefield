package com.zacmods.minefield;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.zacmods.minefield.game.ActiveGame;
import com.zacmods.minefield.game.Difficulty;
import net.fabricmc.fabric.api.permission.v1.PermissionPredicates;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Prediction;
import net.minecraft.server.permissions.PermissionLevel;

import java.util.List;

/** /minefield start | clear | scores | reload | help */
public final class MineFieldCommands {
	private MineFieldCommands() {}

	public static LiteralArgumentBuilder<CommandSourceStack> build(String name) {
		LiteralArgumentBuilder<CommandSourceStack> start = Commands.literal("start")
				.executes(ctx -> start(ctx, Difficulty.BEGINNER, 0, 0, 0));
		for (Difficulty d : new Difficulty[]{Difficulty.BEGINNER, Difficulty.INTERMEDIATE, Difficulty.EXPERT}) {
			start.then(Commands.literal(d.key()).executes(ctx -> start(ctx, d, 0, 0, 0)));
		}
		start.then(Commands.literal("custom")
				.then(Commands.argument("width", IntegerArgumentType.integer(4, 100))
						.then(Commands.argument("depth", IntegerArgumentType.integer(4, 100))
								.then(Commands.argument("mines", IntegerArgumentType.integer(1, 9999))
										.executes(ctx -> start(ctx, Difficulty.CUSTOM,
												IntegerArgumentType.getInteger(ctx, "width"),
												IntegerArgumentType.getInteger(ctx, "depth"),
												IntegerArgumentType.getInteger(ctx, "mines")))))));

		LiteralArgumentBuilder<CommandSourceStack> scores = Commands.literal("scores")
				.executes(ctx -> scores(ctx, null));
		for (Difficulty d : new Difficulty[]{Difficulty.BEGINNER, Difficulty.INTERMEDIATE, Difficulty.EXPERT}) {
			scores.then(Commands.literal(d.key()).executes(ctx -> scores(ctx, d)));
		}

		return Commands.literal(name)
				.executes(MineFieldCommands::help)
				.then(Commands.literal("help").executes(MineFieldCommands::help))
				.then(start)
				.then(Commands.literal("clear").executes(MineFieldCommands::clear)
						.then(Commands.literal("all").requires(PermissionPredicates.require(MineField.id("command.clear_all"), PermissionLevel.GAMEMASTERS)).executes(MineFieldCommands::clearAll)))
				.then(Commands.literal("guide").executes(MineFieldCommands::guide))
				.then(Commands.literal("explosions")
						.executes(ctx -> explosions(ctx, null))
						.then(Commands.literal("on").executes(ctx -> explosions(ctx, true)))
						.then(Commands.literal("off").executes(ctx -> explosions(ctx, false))))
				.then(scores)
				.then(Commands.literal("reload")
						.requires(PermissionPredicates.require(MineField.id("command.reload"), PermissionLevel.GAMEMASTERS))
						.executes(ctx -> {
							MineField.reloadConfig();
							ctx.getSource().sendSuccess(() -> Component.literal("MineField config reloaded."), true);
							return 1;
						}));
	}

	private static int start(CommandContext<CommandSourceStack> ctx, Difficulty d, int width, int depth, int mines) throws CommandSyntaxException {
		CommandSourceStack src = ctx.getSource();
		ServerPlayer player = src.getPlayerOrException();
		if (!MineField.canStart(src)) {
			src.sendFailure(Component.literal("You don't have permission to start MineField games here."));
			return 0;
		}
		if (d != Difficulty.CUSTOM) {
			width = d.width;
			depth = d.depth;
			mines = d.mines;
		} else {
			int max = MineField.config().maxCustomSize;
			if (width > max || depth > max) {
				src.sendFailure(Component.literal("Custom boards can be at most " + max + " tiles on a side (change maxCustomSize in the config)."));
				return 0;
			}
			if (mines >= width * depth) {
				src.sendFailure(Component.literal("That's too many mines for a " + width + "x" + depth + " board (max " + (width * depth - 1) + ")."));
				return 0;
			}
		}
		Direction facing = player.getDirection();
		// The board starts two blocks in front of you, at the level of the ground you're standing on.
		BlockPos ground = BlockPos.containing(player.getX(), player.getY() - 0.05, player.getZ());
		BlockPos start = ground.relative(facing, 2);
		String error = MineField.games().start(player, start, facing, d, width, depth, mines);
		if (error != null) {
			src.sendFailure(Component.literal(error));
			return 0;
		}
		return 1;
	}

	private static int clear(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		CommandSourceStack src = ctx.getSource();
		ServerPlayer player = src.getPlayerOrException();
		ActiveGame game = MineField.games().nearest(player, 48);
		if (game == null) {
			src.sendFailure(Component.literal("There's no MineField board within 48 blocks."));
			return 0;
		}
		boolean allowed = game.board.isOver() || player.getUUID().equals(game.creator) || MineField.isOp(src);
		if (!allowed) {
			src.sendFailure(Component.literal("Only the player who started this game (or an operator) can clear it before it ends."));
			return 0;
		}
		MineField.games().clear(game);
		src.sendSuccess(() -> Component.literal("Board cleared and the ground put back."), false);
		return 1;
	}

	/** Operators: remove every board in the world and put all the ground back (do this before removing the mod). */
	private static int clearAll(CommandContext<CommandSourceStack> ctx) {
		List<ActiveGame> all = new java.util.ArrayList<>(MineField.games().games());
		for (ActiveGame game : all) {
			MineField.games().clear(game);
		}
		int n = all.size();
		ctx.getSource().sendSuccess(() -> Component.literal(n == 0 ? "There are no MineField boards to clear."
				: "Cleared " + n + " MineField board" + (n == 1 ? "" : "s") + " and put the ground back."), true);
		return n;
	}

	private static int scores(CommandContext<CommandSourceStack> ctx, Difficulty only) {
		CommandSourceStack src = ctx.getSource();
		if (MineField.scores() == null) return 0;
		Difficulty[] list = only != null ? new Difficulty[]{only} : new Difficulty[]{Difficulty.BEGINNER, Difficulty.INTERMEDIATE, Difficulty.EXPERT};
		for (Difficulty d : list) {
			List<Scores.Entry> top = MineField.scores().top(d.key());
			src.sendSuccess(() -> Component.literal("— " + d.displayName + " best times —").withStyle(ChatFormatting.GOLD), false);
			if (top.isEmpty()) {
				src.sendSuccess(() -> Component.literal("  (none yet)").withStyle(ChatFormatting.GRAY), false);
				continue;
			}
			int shown = only != null ? top.size() : Math.min(3, top.size());
			for (int i = 0; i < shown; i++) {
				Scores.Entry e = top.get(i);
				String line = "  " + (i + 1) + ". " + Scores.formatTime(e.seconds) + "  " + e.players + "  (" + e.date + ")";
				src.sendSuccess(() -> Component.literal(line), false);
			}
		}
		return 1;
	}

	private static int guide(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		ServerPlayer player = ctx.getSource().getPlayerOrException();
		player.getInventory().placeItemBackInInventory(GuideBook.create(player), Prediction.SERVER_ONLY);
		player.sendSystemMessage(Component.literal("You got the MineField Guide. Open it any time for the rules and the latest best times.")
				.withStyle(ChatFormatting.GREEN));
		return 1;
	}

	/** Shows or changes whether stepping on a mine hurts players. */
	private static int explosions(CommandContext<CommandSourceStack> ctx, Boolean turnOn) {
		CommandSourceStack src = ctx.getSource();
		MineFieldConfig cfg = MineField.config();
		if (turnOn == null) {
			boolean on = !cfg.harmless();
			src.sendSuccess(() -> Component.literal("Mine blasts " + (on ? "hurt players (ON)." : "are harmless (OFF).")), false);
			return on ? 1 : 0;
		}
		if (!MineField.canChangeSettings(src)) {
			src.sendFailure(Component.literal("Only the world's owner or a server operator can change this."));
			return 0;
		}
		cfg.mineMode = turnOn ? "explosion" : "harmless";
		cfg.save();
		src.sendSuccess(() -> Component.literal(turnOn
				? "Mine blasts will now hurt players."
				: "Mine blasts are now harmless: same boom, no damage.").withStyle(ChatFormatting.GREEN), true);
		return 1;
	}

	private static int help(CommandContext<CommandSourceStack> ctx) {
		String[] lines = {
				"MineField: a mine-sweeping puzzle you walk on",
				"/minefield start [beginner|intermediate|expert]: lay a board in front of you",
				"/minefield start custom <width> <depth> <mines>",
				"/minefield clear: remove the nearest board and restore the ground",
				"/minefield clear all: (operators) remove every board",
				"/minefield scores [difficulty]: best times",
				"/minefield guide: get the MineField Guide book",
				"/minefield explosions [on|off]: whether mine blasts hurt players",
				"Walk onto a tile to reveal it. Right-click a tile you can reach to flag it.",
				"Right-click a number whose flags are all placed to open its other neighbours."
		};
		for (int i = 0; i < lines.length; i++) {
			String l = lines[i];
			ChatFormatting color = i == 0 ? ChatFormatting.GOLD : ChatFormatting.WHITE;
			ctx.getSource().sendSuccess(() -> Component.literal(l).withStyle(color), false);
		}
		return 1;
	}
}
