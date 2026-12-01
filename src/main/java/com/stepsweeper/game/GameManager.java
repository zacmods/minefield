package com.stepsweeper.game;

import com.stepsweeper.Scores;
import com.stepsweeper.StepSweeper;
import com.stepsweeper.StepSweeperConfig;
import com.stepsweeper.block.TileBlock;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Prediction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Keeps track of every board in play and connects the rules in Board to the world. */
public final class GameManager {
	private static final int SET_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

	private final List<ActiveGame> games = new ArrayList<>();
	private final Map<UUID, Difficulty> kitChoice = new HashMap<>();
	private int tickCounter;

	public List<ActiveGame> games() {
		return games;
	}

	// ------------------------------------------------------------------ starting

	/**
	 * Builds a board whose near edge starts at `start` (a ground block) and stretches away in `facing`.
	 * Returns an error message, or null on success.
	 */
	public String start(ServerPlayer player, BlockPos start, Direction facing, Difficulty difficulty, int width, int depth, int mines) {
		ServerLevel level = player.level();
		if (facing.getAxis() == Direction.Axis.Y) facing = Direction.NORTH;
		boolean alongZ = facing.getAxis() == Direction.Axis.Z;
		int sizeX = alongZ ? width : depth;
		int sizeZ = alongZ ? depth : width;
		int minX, minZ;
		switch (facing) {
			case SOUTH -> { minX = start.getX() - sizeX / 2; minZ = start.getZ(); }
			case NORTH -> { minX = start.getX() - sizeX / 2; minZ = start.getZ() - sizeZ + 1; }
			case EAST -> { minX = start.getX(); minZ = start.getZ() - sizeZ / 2; }
			default -> { minX = start.getX() - sizeX + 1; minZ = start.getZ() - sizeZ / 2; }
		}
		int y = start.getY();
		int maxX = minX + sizeX - 1, maxZ = minZ + sizeZ - 1;

		if (y < level.getMinY() || y + ActiveGame.HEADROOM > level.getMaxY()) {
			return "There's no room for a board at this height.";
		}
		for (ActiveGame g : games) {
			if (g.overlaps(level, minX, minZ, maxX, maxZ, 2)) {
				return "That's too close to another Minesweeper board.";
			}
		}
		// Make sure nothing valuable or unbreakable is in the way.
		for (int x = minX; x <= maxX; x++) {
			for (int z = minZ; z <= maxZ; z++) {
				for (int dy = 0; dy <= ActiveGame.HEADROOM; dy++) {
					BlockPos p = new BlockPos(x, y + dy, z);
					BlockState s = level.getBlockState(p);
					if (s.hasBlockEntity()) {
						return "There's a chest or other container in the way at " + p.getX() + " " + p.getY() + " " + p.getZ() + ".";
					}
					if (!s.isAir() && s.getDestroySpeed(level, p) < 0) {
						return "There's an unbreakable block in the way at " + p.getX() + " " + p.getY() + " " + p.getZ() + ".";
					}
					if (s.getBlock() instanceof TileBlock) {
						return "There are leftover Minesweeper tiles in the way.";
					}
				}
			}
		}

		Board board = new Board(sizeX, sizeZ, mines, level.getRandom().nextLong());
		ActiveGame game = new ActiveGame(level, minX, y, minZ, board, difficulty, player.getUUID());
		BlockState covered = tileState(Board.COVERED);
		for (int x = minX; x <= maxX; x++) {
			for (int z = minZ; z <= maxZ; z++) {
				for (int dy = 0; dy <= ActiveGame.HEADROOM; dy++) {
					BlockPos p = new BlockPos(x, y + dy, z);
					game.savedPositions.add(p);
					game.savedStates.add(level.getBlockState(p));
					level.setBlock(p, dy == 0 ? covered : air(), SET_FLAGS);
				}
			}
		}
		games.add(game);
		playSound(level, start.above(), "minecraft:block.beacon.activate", 0.8F, 1.4F);
		message(game, Component.literal("A " + game.label() + " board is ready. Walk onto a tile to step on it. Right-click a nearby tile to plant or remove a flag.")
				.withStyle(ChatFormatting.GREEN));
		StepSweeper.LOGGER.info("{} started a {} board at {} {} {}", player.getGameProfile().name(), game.label(), minX, y, minZ);
		return null;
	}

	// ------------------------------------------------------------------ lookups

	public ActiveGame tileOwner(ServerLevel level, BlockPos pos) {
		for (ActiveGame g : games) if (g.isTile(level, pos)) return g;
		return null;
	}

	public ActiveGame aboveOwner(ServerLevel level, BlockPos pos) {
		for (ActiveGame g : games) if (g.isAboveBoard(level, pos)) return g;
		return null;
	}

	public ActiveGame nearest(ServerPlayer player, double maxDistance) {
		ActiveGame best = null;
		double bestDist = maxDistance * maxDistance;
		for (ActiveGame g : games) {
			if (g.level != player.level()) continue;
			double cx = Math.max(g.minX, Math.min(g.maxX() + 1, player.getX()));
			double cz = Math.max(g.minZ, Math.min(g.maxZ() + 1, player.getZ()));
			double dx = player.getX() - cx, dz = player.getZ() - cz, dy = player.getY() - g.y;
			double d = dx * dx + dz * dz + dy * dy;
			if (d <= bestDist) {
				bestDist = d;
				best = g;
			}
		}
		return best;
	}

	// ------------------------------------------------------------------ player actions

	/** Called every server tick. */
	public void tick(MinecraftServer server) {
		tickCounter++;
		if (games.isEmpty()) return;

		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (player.isSpectator() || !player.onGround() || !player.isAlive()) continue;
			BlockPos under = BlockPos.containing(player.getX(), player.getY() - 0.05, player.getZ());
			ActiveGame game = tileOwner(player.level(), under);
			if (game == null || game.board.isOver()) continue;
			int gx = under.getX() - game.minX, gz = under.getZ() - game.minZ;
			if (game.board.isOpen(gx, gz) || game.board.isFlagged(gx, gz)) continue;
			join(game, player);
			apply(game, game.board.reveal(gx, gz), player);
		}

		if (tickCounter % 10 == 0) {
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				for (ActiveGame g : games) {
					if (g.isNear(player.level(), player.getX(), player.getY(), player.getZ(), 6)) {
						player.sendOverlayMessage(statusLine(g));
						break;
					}
				}
			}
		}

		int delay = StepSweeper.config().cleanupDelaySeconds;
		if (delay > 0) {
			long now = System.currentTimeMillis();
			Iterator<ActiveGame> it = games.iterator();
			while (it.hasNext()) {
				ActiveGame g = it.next();
				if (g.endMillis < 0) continue;
				long left = g.endMillis + delay * 1000L - now;
				if (!g.cleanupWarned && left <= 10_000 && delay > 10) {
					g.cleanupWarned = true;
					message(g, Component.literal("This board clears away in 10 seconds.").withStyle(ChatFormatting.GRAY));
				}
				if (left <= 0) {
					restore(g);
					it.remove();
				}
			}
		}
	}

	/**
	 * Right-click on a tile: plant/remove a flag on a covered tile, or "chord" an open number.
	 * Returns true if the click was on an active board (so nothing else should happen).
	 */
	public boolean useTile(ServerPlayer player, BlockPos pos) {
		ActiveGame game = tileOwner(player.level(), pos);
		if (game == null) return false;
		if (game.board.isOver()) return true;
		int gx = pos.getX() - game.minX, gz = pos.getZ() - game.minZ;

		int reach = StepSweeper.config().flagReach;
		int px = (int) Math.floor(player.getX()), pz = (int) Math.floor(player.getZ());
		boolean closeEnough = Math.max(Math.abs(px - pos.getX()), Math.abs(pz - pos.getZ())) <= reach
				&& player.getY() >= game.y && player.getY() <= game.y + 3;
		if (!closeEnough) {
			player.sendOverlayMessage(Component.literal(reach == 1
					? "Walk next to that tile first."
					: "Walk within " + reach + " tiles of that one first.").withStyle(ChatFormatting.YELLOW));
			return true;
		}

		join(game, player);
		if (game.board.isOpen(gx, gz)) {
			apply(game, game.board.chord(gx, gz), player);
			return true;
		}
		if (!game.board.isFlagged(gx, gz) && someoneStandsOn(game, pos)) {
			player.sendOverlayMessage(Component.literal("Someone is standing there.").withStyle(ChatFormatting.YELLOW));
			return true;
		}
		Board.Result r = game.board.toggleFlag(gx, gz);
		apply(game, r, player);
		if (!r.changed.isEmpty()) {
			boolean planted = game.board.isFlagged(gx, gz);
			playSound(game.level, pos.above(), planted ? "minecraft:block.wool.place" : "minecraft:block.wool.break", 0.9F, planted ? 1.2F : 0.9F);
		}
		return true;
	}

	private boolean someoneStandsOn(ActiveGame game, BlockPos pos) {
		for (ServerPlayer p : game.level.players()) {
			if (p.isSpectator()) continue;
			BlockPos under = BlockPos.containing(p.getX(), p.getY() - 0.05, p.getZ());
			if (under.equals(pos)) return true;
		}
		return false;
	}

	private void join(ActiveGame game, ServerPlayer player) {
		game.participants.putIfAbsent(player.getUUID(), player.getGameProfile().name());
	}

	// ------------------------------------------------------------------ results

	private void apply(ActiveGame game, Board.Result r, ServerPlayer actor) {
		if (r.nothingHappened()) return;
		if (game.startMillis < 0 && game.board.status() != Board.Status.READY) {
			game.startMillis = System.currentTimeMillis();
		}
		for (int[] c : r.changed) {
			int value = game.board.visual(c[0], c[1]);
			if (value == Board.WRONG_FLAG && !StepSweeper.config().showWrongFlags) value = Board.FLAGGED;
			game.level.setBlock(new BlockPos(game.minX + c[0], game.y, game.minZ + c[1]), tileState(value), SET_FLAGS);
		}
		if (r.hitMine) {
			lose(game, r, actor);
		} else if (r.won) {
			win(game);
		} else if (!r.changed.isEmpty() && game.board.status() == Board.Status.PLAYING) {
			int[] first = r.changed.get(0);
			boolean flagOnly = r.changed.size() == 1 && game.board.visual(first[0], first[1]) <= Board.FLAGGED;
			if (!flagOnly) {
				float pitch = r.changed.size() > 1 ? 1.6F : 1.2F;
				playSound(game.level, new BlockPos(game.minX + first[0], game.y + 1, game.minZ + first[1]), "minecraft:block.note_block.hat", 0.7F, pitch);
			}
		}
	}

	private void lose(ActiveGame game, Board.Result r, ServerPlayer actor) {
		game.endMillis = System.currentTimeMillis();
		double cx = game.minX + r.mineX + 0.5, cy = game.y + 1.0, cz = game.minZ + r.mineZ + 0.5;
		StepSweeperConfig cfg = StepSweeper.config();
		if (cfg.harmless()) {
			game.level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, cx, cy, cz, 1, 0.0, 0.0, 0.0, 0.0);
			playSound(game.level, BlockPos.containing(cx, cy, cz), "minecraft:entity.generic.explode", 1.5F, 1.0F);
		} else {
			// NONE: hurts and knocks back nearby entities, never breaks blocks.
			game.level.explode((Entity) null, cx, cy, cz, Math.max(0.1F, cfg.explosionPower), Level.ExplosionInteraction.NONE);
		}
		String who = actor != null ? actor.getGameProfile().name() : "Someone";
		message(game, Component.literal("BOOM! " + who + " stepped on a mine after " + Scores.formatTime(game.elapsedSeconds())
				+ ". Game over." + clearHint()).withStyle(ChatFormatting.RED));
	}

	private void win(ActiveGame game) {
		game.endMillis = System.currentTimeMillis();
		double seconds = game.elapsedSeconds();
		double cx = game.minX + game.board.sizeX() / 2.0, cz = game.minZ + game.board.sizeZ() / 2.0;
		game.level.sendParticles(ParticleTypes.HAPPY_VILLAGER, cx, game.y + 1.5, cz,
				game.board.sizeX() * game.board.sizeZ(), game.board.sizeX() / 2.0, 0.6, game.board.sizeZ() / 2.0, 0.0);
		game.level.sendParticles(ParticleTypes.END_ROD, cx, game.y + 2.0, cz, 80, game.board.sizeX() / 3.0, 1.5, game.board.sizeZ() / 3.0, 0.05);
		playSound(game.level, BlockPos.containing(cx, game.y + 1, cz), "minecraft:ui.toast.challenge_complete", 1.0F, 1.0F);

		String names = String.join(" + ", game.participants.values());
		message(game, Component.literal("Cleared! " + game.label() + " solved in " + Scores.formatTime(seconds) + " by " + names + ".")
				.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));

		if (game.difficulty != Difficulty.CUSTOM && StepSweeper.scores() != null) {
			int rank = StepSweeper.scores().submit(game.difficulty.key(), names, seconds);
			if (rank == 1) {
				message(game, Component.literal("New " + game.difficulty.displayName + " record!").withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD));
			} else if (rank > 0) {
				message(game, Component.literal("That's #" + rank + " on the " + game.difficulty.displayName + " best times.").withStyle(ChatFormatting.AQUA));
			}
		}
		giveRewards(game);
		if (!clearHint().isEmpty()) message(game, Component.literal(clearHint().trim()).withStyle(ChatFormatting.GRAY));
	}

	private String clearHint() {
		int delay = StepSweeper.config().cleanupDelaySeconds;
		return delay > 0 ? " The board clears in " + delay + " seconds." : " Use /stepsweeper clear to remove the board.";
	}

	private void giveRewards(ActiveGame game) {
		List<StepSweeperConfig.Reward> list = StepSweeper.config().rewards.get(game.difficulty.key());
		if (list == null || list.isEmpty()) return;
		MinecraftServer server = game.level.getServer();
		List<ServerPlayer> winners = new ArrayList<>();
		if (StepSweeper.config().rewardAllParticipants) {
			for (UUID id : game.participants.keySet()) {
				ServerPlayer p = server.getPlayerList().getPlayer(id);
				if (p != null) winners.add(p);
			}
		} else if (!game.participants.isEmpty()) {
			UUID last = null;
			for (UUID id : game.participants.keySet()) last = id;
			ServerPlayer p = server.getPlayerList().getPlayer(last);
			if (p != null) winners.add(p);
		}
		for (ServerPlayer p : winners) {
			StringBuilder got = new StringBuilder();
			for (StepSweeperConfig.Reward reward : list) {
				if (reward == null || reward.item == null || reward.count <= 0) continue;
				Item item;
				try {
					item = BuiltInRegistries.ITEM.getValue(Identifier.parse(reward.item));
				} catch (Exception e) {
					StepSweeper.LOGGER.warn("Bad reward item id in config: {}", reward.item);
					continue;
				}
				if (item == null || item == Items.AIR) {
					StepSweeper.LOGGER.warn("Unknown reward item in config: {}", reward.item);
					continue;
				}
				int left = reward.count;
				while (left > 0) {
					int n = Math.min(left, 64);
					p.getInventory().placeItemBackInInventory(new ItemStack(item, n), Prediction.SERVER_ONLY);
					left -= n;
				}
				if (!got.isEmpty()) got.append(", ");
				got.append(reward.count).append("x ").append(new ItemStack(item).getHoverName().getString());
			}
			if (!got.isEmpty()) {
				p.sendSystemMessage(Component.literal("Reward: " + got).withStyle(ChatFormatting.GREEN));
			}
		}
	}

	// ------------------------------------------------------------------ clearing

	public void clear(ActiveGame game) {
		restore(game);
		games.remove(game);
	}

	public void clearAll() {
		for (ActiveGame g : games) restore(g);
		games.clear();
	}

	/** Puts the original ground back and lifts anyone who would end up inside it. */
	private void restore(ActiveGame game) {
		for (int i = 0; i < game.savedPositions.size(); i++) {
			game.level.setBlock(game.savedPositions.get(i), game.savedStates.get(i), SET_FLAGS);
		}
		for (ServerPlayer p : game.level.players()) {
			if (!game.isNear(p.level(), p.getX(), p.getY(), p.getZ(), 0.5)) continue;
			BlockPos feet = p.blockPosition();
			int safeY = feet.getY();
			int limit = game.level.getMaxY() - 2;
			while (safeY < limit && !(game.level.getBlockState(new BlockPos(feet.getX(), safeY, feet.getZ())).isAir()
					&& game.level.getBlockState(new BlockPos(feet.getX(), safeY + 1, feet.getZ())).isAir())) {
				safeY++;
			}
			if (safeY != feet.getY()) {
				p.connection.teleport(p.getX(), safeY, p.getZ(), p.getYRot(), p.getXRot());
			}
		}
	}

	// ------------------------------------------------------------------ kit item

	public Difficulty kitChoice(ServerPlayer player) {
		return kitChoice.getOrDefault(player.getUUID(), Difficulty.BEGINNER);
	}

	public Difficulty cycleKitChoice(ServerPlayer player) {
		Difficulty next = kitChoice(player).nextPreset();
		kitChoice.put(player.getUUID(), next);
		return next;
	}

	// ------------------------------------------------------------------ helpers

	private static BlockState tileState(int value) {
		return StepSweeper.TILE.defaultBlockState().setValue(TileBlock.TILE, value);
	}

	private static BlockState air() {
		return net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
	}

	private Component statusLine(ActiveGame g) {
		Board b = g.board;
		String state = switch (b.status()) {
			case READY -> "Step on any tile to begin";
			case PLAYING -> "Time " + Scores.formatTime(g.elapsedSeconds());
			case WON -> "Cleared in " + Scores.formatTime(g.elapsedSeconds());
			case LOST -> "Game over";
		};
		ChatFormatting color = switch (b.status()) {
			case WON -> ChatFormatting.GOLD;
			case LOST -> ChatFormatting.RED;
			default -> ChatFormatting.WHITE;
		};
		return Component.literal(g.label() + "   Flags " + b.flagCount() + "/" + b.mineCount() + "   " + state).withStyle(color);
	}

	/** Sends a chat message to everyone taking part or standing near the board. */
	private void message(ActiveGame game, Component text) {
		for (ServerPlayer p : game.level.players()) {
			if (game.participants.containsKey(p.getUUID()) || p.getUUID().equals(game.creator)
					|| game.isNear(p.level(), p.getX(), p.getY(), p.getZ(), 16)) {
				p.sendSystemMessage(text);
			}
		}
	}

	private static void playSound(ServerLevel level, BlockPos pos, String id, float volume, float pitch) {
		SoundEvent sound = BuiltInRegistries.SOUND_EVENT.getValue(Identifier.parse(id));
		if (sound != null) level.playSound(null, pos, sound, SoundSource.BLOCKS, volume, pitch);
	}
}
