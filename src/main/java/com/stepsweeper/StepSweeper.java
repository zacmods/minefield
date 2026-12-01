package com.stepsweeper;

import com.stepsweeper.block.TileBlock;
import com.stepsweeper.game.GameManager;
import com.stepsweeper.item.KitItem;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permission;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class StepSweeper implements ModInitializer {
	public static final String MOD_ID = "stepsweeper";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	public static Block TILE;
	public static Item KIT;

	private static StepSweeperConfig config;
	private static Scores scores;
	private static final GameManager GAMES = new GameManager();

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}

	public static StepSweeperConfig config() { return config; }
	public static Scores scores() { return scores; }
	public static GameManager games() { return GAMES; }
	public static void reloadConfig() { config = StepSweeperConfig.load(); }

	/** True if the permission set reaches the given vanilla op level (0 = everyone ... 4 = owner). */
	public static boolean hasLevel(PermissionSet permissions, int level) {
		Permission needed = switch (level) {
			case 0 -> null;
			case 1 -> Permissions.COMMANDS_MODERATOR;
			case 2 -> Permissions.COMMANDS_GAMEMASTER;
			case 3 -> Permissions.COMMANDS_ADMIN;
			default -> Permissions.COMMANDS_OWNER;
		};
		return needed == null || permissions.hasPermission(needed);
	}

	public static boolean canStart(CommandSourceStack source) {
		return hasLevel(source.permissions(), config.startPermissionLevel);
	}

	public static boolean canStart(ServerPlayer player) {
		return canStart(player.createCommandSourceStack());
	}

	public static boolean isOp(CommandSourceStack source) {
		return hasLevel(source.permissions(), 2);
	}

	@Override
	public void onInitialize() {
		config = StepSweeperConfig.load();

		ResourceKey<Block> tileKey = ResourceKey.create(Registries.BLOCK, id("tile"));
		TILE = Registry.register(BuiltInRegistries.BLOCK, tileKey, new TileBlock(BlockBehaviour.Properties.of()
				.mapColor(MapColor.GRASS)
				.strength(1.5F, 3600000.0F)
				.sound(SoundType.GRASS)
				.noLootTable()
				.setId(tileKey)));

		ResourceKey<Item> kitKey = ResourceKey.create(Registries.ITEM, id("kit"));
		KIT = Registry.register(BuiltInRegistries.ITEM, kitKey, new KitItem(new Item.Properties().stacksTo(1).setId(kitKey)));

		CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.TOOLS_AND_UTILITIES).register(output -> output.accept(KIT));

		ServerLifecycleEvents.SERVER_STARTED.register(server ->
				scores = new Scores(server.getWorldPath(LevelResource.ROOT).resolve("stepsweeper_scores.json")));
		// Boards don't survive a restart: put the ground back before the world saves.
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			GAMES.clearAll();
			scores = null;
		});
		ServerTickEvents.END_SERVER_TICK.register(GAMES::tick);

		UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			if (player.isSpectator()) return InteractionResult.PASS;
			BlockPos pos = hit.getBlockPos();
			if (level.isClientSide()) {
				// The client can't see the game, so just stop it placing blocks on tiles; the server decides the rest.
				return level.getBlockState(pos).getBlock() instanceof TileBlock ? InteractionResult.SUCCESS : InteractionResult.PASS;
			}
			if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel sl)) return InteractionResult.PASS;
			if (GAMES.tileOwner(sl, pos) != null) {
				if (hand == InteractionHand.MAIN_HAND) GAMES.useTile(sp, pos);
				return InteractionResult.SUCCESS;
			}
			// No building bridges over the minefield.
			if (player.getItemInHand(hand).getItem() instanceof BlockItem && GAMES.aboveOwner(sl, pos.relative(hit.getDirection())) != null) {
				sp.sendOverlayMessage(Component.literal("No building over the minefield!").withStyle(ChatFormatting.YELLOW));
				return InteractionResult.FAIL;
			}
			return InteractionResult.PASS;
		});

		PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) ->
				!(level instanceof ServerLevel sl) || GAMES.tileOwner(sl, pos) == null);

		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
			dispatcher.register(SweepCommands.build("stepsweeper"));
			dispatcher.register(SweepCommands.build("minesweeper"));
		});

		LOGGER.info("Step Sweeper loaded. Watch your step.");
	}
}
