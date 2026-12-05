package com.zacmods.minefield;

import com.zacmods.minefield.block.TileBlock;
import com.zacmods.minefield.game.GameManager;
import com.zacmods.minefield.item.KitItem;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;

import java.nio.file.Path;
import java.util.List;
import org.slf4j.LoggerFactory;

public class MineField implements ModInitializer {
	public static final String MOD_ID = "minefield";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	public static Block TILE;
	public static Item KIT;

	private static MineFieldConfig config;
	private static Scores scores;
	private static final GameManager GAMES = new GameManager();

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}

	public static MineFieldConfig config() { return config; }
	public static Scores scores() { return scores; }
	public static GameManager games() { return GAMES; }
	public static void reloadConfig() { config = MineFieldConfig.load(); }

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

	/** Game settings can be changed by the world's owner in single player / LAN (no cheats needed) or by an operator. */
	public static boolean canChangeSettings(CommandSourceStack source) {
		if (isOp(source)) return true;
		ServerPlayer player = source.getPlayer();
		return player != null && source.getServer().isSingleplayerOwner(player.nameAndId());
	}

	public static boolean canChangeSettings(ServerPlayer player) {
		return canChangeSettings(player.createCommandSourceStack());
	}

	private static Component tooltip(String line) {
		return Component.literal(line).withStyle(style -> style.withItalic(false).withColor(ChatFormatting.GRAY));
	}

	@Override
	public void onInitialize() {
		config = MineFieldConfig.load();

		ResourceKey<Block> tileKey = ResourceKey.create(Registries.BLOCK, id("tile"));
		TILE = Registry.register(BuiltInRegistries.BLOCK, tileKey, new TileBlock(BlockBehaviour.Properties.of()
				.mapColor(MapColor.GRASS)
				.strength(1.5F, 3600000.0F)
				.sound(SoundType.GRASS)
				.noLootTable()
				.setId(tileKey)));

		ResourceKey<Item> kitKey = ResourceKey.create(Registries.ITEM, id("kit"));
		KIT = Registry.register(BuiltInRegistries.ITEM, kitKey, new KitItem(new Item.Properties()
				.stacksTo(1)
				.component(DataComponents.LORE, new ItemLore(List.of(
						tooltip("Right-click ground: lay a board"),
						tooltip("Sneak + right-click: change difficulty"))))
				.setId(kitKey)));

		CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.TOOLS_AND_UTILITIES).register(output -> output.accept(KIT));

		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			Path world = server.getWorldPath(LevelResource.ROOT);
			scores = new Scores(world.resolve("minefield_scores.json"));
			GAMES.load(server, world.resolve("minefield_boards.json"));
		});
		// Boards stay in the world when it closes, and pick up where they left off next time.
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			GAMES.unload();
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

		// Rewrite the guide's best-times pages just before the book opens.
		UseItemCallback.EVENT.register((player, level, hand) -> {
			if (!level.isClientSide() && player instanceof ServerPlayer sp) {
				ItemStack stack = player.getItemInHand(hand);
				if (GuideBook.isGuide(stack)) {
					GuideBook.refresh(stack, sp);
					sp.containerMenu.broadcastChanges();
				}
			}
			return InteractionResult.PASS;
		});

		PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) ->
				!(level instanceof ServerLevel sl) || GAMES.tileOwner(sl, pos) == null);

		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
			dispatcher.register(MineFieldCommands.build("minefield"));
			dispatcher.register(MineFieldCommands.build("minesweeper"));
		});

		LOGGER.info("MineField loaded. Watch your step.");
	}
}
