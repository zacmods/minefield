package com.stepsweeper;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.stepsweeper.game.ActiveGame;
import com.stepsweeper.game.Difficulty;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/** /stepsweeper (also /minesweeper) start | clear | scores | reload | help */
public final class SweepCommands {
	private SweepCommands() {}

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
				.executes(SweepCommands::help)
				.then(Commands.literal("help").executes(SweepCommands::help))
				.then(start)
				.then(Commands.literal("clear").executes(SweepCommands::clear))
				.then(scores)
				.then(Commands.literal("reload")
						.requires(StepSweeper::isOp)
						.executes(ctx -> {
							StepSweeper.reloadConfig();
							ctx.getSource().sendSuccess(() -> Component.literal("Step Sweeper config reloaded."), true);
							return 1;
						}));
	}

	private static int start(CommandContext<CommandSourceStack> ctx, Difficulty d, int width, int depth, int mines) throws CommandSyntaxException {
		CommandSourceStack src = ctx.getSource();
		ServerPlayer player = src.getPlayerOrException();
		if (!StepSweeper.canStart(src)) {
			src.sendFailure(Component.literal("You don't have permission to start Minesweeper games here."));
			return 0;
		}
		if (d != Difficulty.CUSTOM) {
			width = d.width;
			depth = d.depth;
			mines = d.mines;
		} else {
			int max = StepSweeper.config().maxCustomSize;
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
		String error = StepSweeper.games().start(player, start, facing, d, width, depth, mines);
		if (error != null) {
			src.sendFailure(Component.literal(error));
			return 0;
		}
		return 1;
	}

	private static int clear(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		CommandSourceStack src = ctx.getSource();
		ServerPlayer player = src.getPlayerOrException();
		ActiveGame game = StepSweeper.games().nearest(player, 48);
		if (game == null) {
			src.sendFailure(Component.literal("There's no Minesweeper board within 48 blocks."));
			return 0;
		}
		boolean allowed = game.board.isOver() || player.getUUID().equals(game.creator) || StepSweeper.isOp(src);
		if (!allowed) {
			src.sendFailure(Component.literal("Only the player who started this game (or an operator) can clear it before it ends."));
			return 0;
		}
		StepSweeper.games().clear(game);
		src.sendSuccess(() -> Component.literal("Board cleared and the ground put back."), false);
		return 1;
	}

	private static int scores(CommandContext<CommandSourceStack> ctx, Difficulty only) {
		CommandSourceStack src = ctx.getSource();
		if (StepSweeper.scores() == null) return 0;
		Difficulty[] list = only != null ? new Difficulty[]{only} : new Difficulty[]{Difficulty.BEGINNER, Difficulty.INTERMEDIATE, Difficulty.EXPERT};
		for (Difficulty d : list) {
			List<Scores.Entry> top = StepSweeper.scores().top(d.key());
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

	private static int help(CommandContext<CommandSourceStack> ctx) {
		String[] lines = {
				"Step Sweeper: Minesweeper you walk on",
				"/stepsweeper start [beginner|intermediate|expert]: lay a board in front of you",
				"/stepsweeper start custom <width> <depth> <mines>",
				"/stepsweeper clear: remove the nearest board and restore the ground",
				"/stepsweeper scores [difficulty]: best times",
				"Walk onto a tile to reveal it. Right-click a tile next to you to flag it.",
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
