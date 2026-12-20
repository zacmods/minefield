package com.zacmods.minefield;

import com.zacmods.minefield.block.TileBlock;
import com.zacmods.minefield.game.GameManager;
import com.zacmods.minefield.item.KitItem;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.slf4j.Logger;

import java.nio.file.Path;
import java.util.List;
import org.slf4j.LoggerFactory;

@Mod(MineField.MOD_ID)
public class MineField {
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

	public MineField(IEventBus modBus) {
		config = MineFieldConfig.load();

		modBus.addListener(RegisterEvent.class, MineField::register);
		modBus.addListener(BuildCreativeModeTabContentsEvent.class, event -> {
			if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) event.accept(KIT);
		});

		IEventBus game = NeoForge.EVENT_BUS;
		game.addListener(ServerStartedEvent.class, event -> {
			Path world = event.getServer().getWorldPath(LevelResource.ROOT);
			scores = new Scores(world.resolve("minefield_scores.json"));
			GAMES.load(event.getServer(), world.resolve("minefield_boards.json"));
		});
		// Boards stay in the world when it closes, and pick up where they left off next time.
		game.addListener(ServerStoppingEvent.class, event -> {
			GAMES.unload();
			scores = null;
		});
		game.addListener(ServerTickEvent.Post.class, event -> GAMES.tick(event.getServer()));

		game.addListener(PlayerInteractEvent.RightClickBlock.class, event -> {
			InteractionResult result = useBlock(event.getEntity(), event.getLevel(), event.getHand(), event.getHitVec());
			if (result != InteractionResult.PASS) {
				// A cancelled click still reaches the server, which runs this again and decides the rest.
				event.setCanceled(true);
				event.setCancellationResult(result);
			}
		});

		// Rewrite the guide's best-times pages just before the book opens.
		game.addListener(PlayerInteractEvent.RightClickItem.class, event -> {
			if (!event.getLevel().isClientSide() && event.getEntity() instanceof ServerPlayer sp) {
				ItemStack stack = event.getItemStack();
				if (GuideBook.isGuide(stack)) {
					GuideBook.refresh(stack, sp);
					sp.containerMenu.broadcastChanges();
				}
			}
		});

		game.addListener(BreakBlockEvent.class, event -> {
			if (event.getLevel() instanceof ServerLevel sl && GAMES.tileOwner(sl, event.getPos()) != null) {
				event.setCanceled(true);
				event.setNotifyClient(true);
			}
		});

		game.addListener(RegisterCommandsEvent.class, event ->
				event.getDispatcher().register(MineFieldCommands.build("minefield")));

		LOGGER.info("MineField loaded. Watch your step.");
	}

	private static void register(RegisterEvent event) {
		event.register(Registries.BLOCK, helper -> {
			ResourceKey<Block> tileKey = ResourceKey.create(Registries.BLOCK, id("tile"));
			TILE = new TileBlock(BlockBehaviour.Properties.of()
					.mapColor(MapColor.GRASS)
					.strength(1.5F, 3600000.0F)
					.sound(BlockSoundSets.GRASS)
					.noLootTable()
					.setId(tileKey));
			helper.register(tileKey, TILE);
		});
		event.register(Registries.ITEM, helper -> {
			ResourceKey<Item> kitKey = ResourceKey.create(Registries.ITEM, id("kit"));
			KIT = new KitItem(new Item.Properties()
					.stacksTo(1)
					.component(DataComponents.LORE, new ItemLore(List.of(
							tooltip("Right-click ground: lay a board"),
							tooltip("Sneak + right-click: change difficulty"))))
					.setId(kitKey));
			helper.register(kitKey, KIT);
		});
	}

	private static InteractionResult useBlock(Player player, Level level, InteractionHand hand, BlockHitResult hit) {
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
	}
}
