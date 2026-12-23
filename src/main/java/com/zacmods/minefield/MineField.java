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
import net.minecraftforge.common.util.Result;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.bus.BusGroup;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.RegisterEvent;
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

	public MineField(FMLJavaModLoadingContext context) {
		config = MineFieldConfig.load();

		BusGroup modBus = context.getModBusGroup();
		RegisterEvent.getBus(modBus).addListener(MineField::register);
		BuildCreativeModeTabContentsEvent.BUS.addListener(event -> {
			if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) event.accept(KIT);
		});

		ServerStartedEvent.BUS.addListener(event -> {
			Path world = event.getServer().getWorldPath(LevelResource.ROOT);
			scores = new Scores(world.resolve("minefield_scores.json"));
			GAMES.load(event.getServer(), world.resolve("minefield_boards.json"));
		});
		// Boards stay in the world when it closes, and pick up where they left off next time.
		ServerStoppingEvent.BUS.addListener(event -> {
			GAMES.unload();
			scores = null;
		});
		TickEvent.ServerTickEvent.Post.BUS.addListener(event -> GAMES.tick(event.server()));

		// Returning true cancels the click. A cancelled click still reaches the server, which runs this again and decides the rest.
		PlayerInteractEvent.RightClickBlock.BUS.addListener(event -> {
			InteractionResult result = useBlock(event.getEntity(), event.getLevel(), event.getHand(), event.getHitVec());
			if (result == InteractionResult.PASS) return false;
			event.setCancellationResult(result);
			return true;
		});

		// Rewrite the guide's best-times pages just before the book opens.
		PlayerInteractEvent.RightClickItem.BUS.addListener(event -> {
			if (!event.getLevel().isClientSide() && event.getEntity() instanceof ServerPlayer sp) {
				ItemStack stack = event.getItemStack();
				if (GuideBook.isGuide(stack)) {
					GuideBook.refresh(stack, sp);
					sp.containerMenu.broadcastChanges();
				}
			}
		});

		// Forge blocks a break when the result is DENY (and then tells the client the tile is still there).
		BlockEvent.BreakEvent.BUS.addListener(event -> {
			if (event.getLevel() instanceof ServerLevel sl && GAMES.tileOwner(sl, event.getPos()) != null) {
				event.setResult(Result.DENY);
			}
		});

		RegisterCommandsEvent.BUS.addListener(event ->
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
			helper.register(id("tile"), TILE);
		});
		event.register(Registries.ITEM, helper -> {
			ResourceKey<Item> kitKey = ResourceKey.create(Registries.ITEM, id("kit"));
			KIT = new KitItem(new Item.Properties()
					.stacksTo(1)
					.component(DataComponents.LORE, new ItemLore(List.of(
							tooltip("Right-click ground: lay a board"),
							tooltip("Sneak + right-click: change difficulty"))))
					.setId(kitKey));
			helper.register(id("kit"), KIT);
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
