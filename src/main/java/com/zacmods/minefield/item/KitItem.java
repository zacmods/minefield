package com.zacmods.minefield.item;

import com.zacmods.minefield.MineField;
import com.zacmods.minefield.game.Difficulty;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/**
 * MineField Kit: right-click the ground to lay a board in front of you.
 * Sneak + right-click to switch between Beginner, Intermediate and Expert.
 */
public class KitItem extends Item {
	public KitItem(Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		if (player.isShiftKeyDown()) {
			if (player instanceof ServerPlayer sp) cycle(sp);
			return InteractionResult.SUCCESS;
		}
		if (player instanceof ServerPlayer sp) {
			Difficulty d = MineField.games().kitChoice(sp);
			sp.displayClientMessage(Component.literal("Kit set to " + d.displayName + ". Right-click the ground to lay the board (sneak to change).")
					.withStyle(ChatFormatting.YELLOW), true);
		}
		return InteractionResult.PASS;
	}

	@Override
	public InteractionResult useOn(UseOnContext context) {
		Player player = context.getPlayer();
		if (player == null) return InteractionResult.PASS;
		if (!(player instanceof ServerPlayer sp)) return InteractionResult.SUCCESS;
		if (sp.isShiftKeyDown()) {
			cycle(sp);
			return InteractionResult.SUCCESS;
		}
		if (!MineField.canStart(sp)) {
			sp.sendSystemMessage(Component.literal("You don't have permission to start MineField games here.").withStyle(ChatFormatting.RED));
			return InteractionResult.FAIL;
		}
		Difficulty d = MineField.games().kitChoice(sp);
		Direction facing = sp.getDirection();
		String error = MineField.games().start(sp, context.getClickedPos(), facing, d, d.width, d.depth, d.mines);
		if (error != null) {
			sp.sendSystemMessage(Component.literal(error).withStyle(ChatFormatting.RED));
			return InteractionResult.FAIL;
		}
		return InteractionResult.SUCCESS;
	}

	private static void cycle(ServerPlayer sp) {
		Difficulty d = MineField.games().cycleKitChoice(sp);
		sp.displayClientMessage(Component.literal("MineField Kit: " + d.displayName + " (" + d.width + "x" + d.depth + ", " + d.mines + " mines)")
				.withStyle(ChatFormatting.AQUA), true);
	}
}
