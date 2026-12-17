package au.devstudio.oploot;

import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.block.enums.ChestType;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ContainerComponent;
import net.minecraft.component.type.FireworksComponent;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.potion.Potion;
import net.minecraft.potion.Potions;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

public class OpLoot implements ModInitializer {

	@Override
	public void onInitialize() {
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
			dispatcher.register(
				CommandManager.literal("oploot")
					// Operators / command-enabled worlds only (permission level 2, "gamemasters").
					// If this line fails to compile on your exact build, see the README.
					.requires(CommandManager.requirePermissionLevel(CommandManager.GAMEMASTERS_CHECK))
					.executes(this::giveLoot)
					.then(CommandManager.literal("build").executes(this::buildStorage))
					.then(CommandManager.literal("replace").executes(this::replaceChests))
			)
		);
	}

	private int giveLoot(CommandContext<ServerCommandSource> ctx) {
		ServerCommandSource source = ctx.getSource();
		ServerPlayerEntity player = source.getPlayer();
		if (player == null) {
			source.sendError(Text.literal("/oploot can only be run by a player."));
			return 0;
		}

		for (ItemStack shulker : createLoot(source.getServer().getRegistryManager())) {
			give(player, shulker);
		}

		source.sendFeedback(() -> Text.literal("Here's your OP loot! (23 shulker boxes)").formatted(Formatting.GREEN), false);
		return 1;
	}

	/** One 5-high double chest tower per shulker, every slot filled with copies of it. */
	private int buildStorage(CommandContext<ServerCommandSource> ctx) {
		ServerCommandSource source = ctx.getSource();
		ServerPlayerEntity player = source.getPlayer();
		if (player == null) {
			source.sendError(Text.literal("/oploot build can only be run by a player."));
			return 0;
		}

		ServerWorld world = source.getWorld();
		List<ItemStack> loot = createLoot(source.getServer().getRegistryManager());
		Direction forward = player.getHorizontalFacing();
		Direction right = forward.rotateYClockwise();
		int width = loot.size() * 2;
		// Wall starts 3 blocks in front of the player, centred on them.
		BlockPos start = player.getBlockPos().offset(forward, 3).offset(right, -width / 2);

		for (int x = 0; x < width; x++) {
			for (int y = 0; y < 5; y++) {
				if (!world.getBlockState(start.offset(right, x).up(y)).isReplaceable()) {
					source.sendError(Text.literal("Not enough room. You need a clear space " + width
						+ " blocks wide and 5 high, 3 blocks in front of you."));
					return 0;
				}
			}
		}

		for (int x = 0; x < width; x++) {
			ItemStack shulker = loot.get(x / 2);
			BlockState chest = Blocks.CHEST.getDefaultState()
				.with(ChestBlock.FACING, forward.getOpposite())
				.with(ChestBlock.CHEST_TYPE, x % 2 == 0 ? ChestType.RIGHT : ChestType.LEFT);
			for (int y = 0; y < 5; y++) {
				BlockPos pos = start.offset(right, x).up(y);
				world.setBlockState(pos, chest, Block.NOTIFY_LISTENERS);
				if (world.getBlockEntity(pos) instanceof ChestBlockEntity entity) {
					for (int slot = 0; slot < entity.size(); slot++) {
						entity.setStack(slot, shulker.copy());
					}
					entity.markDirty();
				}
			}
		}

		source.sendFeedback(() -> Text.literal("Built " + loot.size() + " chest towers!").formatted(Formatting.GREEN), false);
		return 1;
	}

	/** Fills the nearest 240 chests within 100 blocks. A double chest counts as one. */
	private int replaceChests(CommandContext<ServerCommandSource> ctx) {
		ServerCommandSource source = ctx.getSource();
		ServerPlayerEntity player = source.getPlayer();
		if (player == null) {
			source.sendError(Text.literal("/oploot replace can only be run by a player."));
			return 0;
		}

		ServerWorld world = source.getWorld();
		BlockPos centre = player.getBlockPos();
		Set<BlockPos> found = new HashSet<>();

		for (int cx = (centre.getX() - 100) >> 4; cx <= (centre.getX() + 100) >> 4; cx++) {
			for (int cz = (centre.getZ() - 100) >> 4; cz <= (centre.getZ() + 100) >> 4; cz++) {
				WorldChunk chunk = world.getChunkManager().getWorldChunk(cx, cz);
				if (chunk == null) continue;
				for (BlockEntity be : chunk.getBlockEntities().values()) {
					if (!(be instanceof ChestBlockEntity) || be.getPos().getSquaredDistance(centre) > 100 * 100) continue;
					BlockPos pos = be.getPos();
					BlockState state = be.getCachedState();
					// Count a double chest once, by its right half.
					if (state.get(ChestBlock.CHEST_TYPE) == ChestType.LEFT) pos = otherHalf(pos, state);
					found.add(pos.toImmutable());
				}
			}
		}

		if (found.isEmpty()) {
			source.sendError(Text.literal("No chests found within 100 blocks."));
			return 0;
		}

		List<BlockPos> chests = new ArrayList<>(found);
		chests.sort(Comparator.comparingDouble((BlockPos p) -> p.getSquaredDistance(centre)));
		if (chests.size() > 240) chests = new ArrayList<>(chests.subList(0, 240));
		chests.sort(Comparator.comparingInt((BlockPos p) -> p.getX())
			.thenComparingInt(p -> p.getZ())
			.thenComparingInt(p -> p.getY()));

		// Every chest in the same column gets the same shulker.
		List<ItemStack> loot = createLoot(source.getServer().getRegistryManager());
		Map<Long, ItemStack> columns = new LinkedHashMap<>();
		for (BlockPos pos : chests) {
			long key = BlockPos.asLong(pos.getX(), 0, pos.getZ());
			ItemStack shulker = columns.computeIfAbsent(key, k -> loot.get(columns.size() % loot.size()));
			fillChest(world, pos, shulker);
			BlockState state = world.getBlockState(pos);
			if (state.get(ChestBlock.CHEST_TYPE) != ChestType.SINGLE) {
				fillChest(world, otherHalf(pos, state), shulker);
			}
		}

		int count = chests.size();
		source.sendFeedback(() -> Text.literal("Filled " + count + " of 240 chests.").formatted(Formatting.GREEN), false);
		return count;
	}

	private static BlockPos otherHalf(BlockPos pos, BlockState state) {
		Direction facing = state.get(ChestBlock.FACING);
		return pos.offset(state.get(ChestBlock.CHEST_TYPE) == ChestType.LEFT
			? facing.rotateYClockwise() : facing.rotateYCounterclockwise());
	}

	private static void fillChest(ServerWorld world, BlockPos pos, ItemStack stack) {
		if (world.getBlockEntity(pos) instanceof ChestBlockEntity chest) {
			for (int slot = 0; slot < chest.size(); slot++) {
				chest.setStack(slot, stack.copy());
			}
			chest.markDirty();
		}
	}

	private static List<ItemStack> createLoot(RegistryWrapper.WrapperLookup lookup) {
		List<ItemStack> loot = new ArrayList<>();

		// --- Food ---
		loot.add(box(Items.YELLOW_SHULKER_BOX, "Enchanted Golden Apples", Formatting.GOLD,
			fill(() -> new ItemStack(Items.ENCHANTED_GOLDEN_APPLE, 64))));
		loot.add(box(Items.ORANGE_SHULKER_BOX, "Golden Apples", Formatting.YELLOW,
			fill(() -> new ItemStack(Items.GOLDEN_APPLE, 64))));

		// --- Potions: one shulker per potion type, 27 each (potions don't stack) ---
		loot.add(box(Items.RED_SHULKER_BOX, "Strength II Potions", Formatting.DARK_RED,
			fill(() -> potion(Potions.STRONG_STRENGTH))));
		loot.add(box(Items.LIGHT_BLUE_SHULKER_BOX, "Speed II Potions", Formatting.AQUA,
			fill(() -> potion(Potions.STRONG_SWIFTNESS))));
		loot.add(box(Items.PINK_SHULKER_BOX, "Fire Resistance Potions", Formatting.GOLD,
			fill(() -> potion(Potions.LONG_FIRE_RESISTANCE))));

		// --- Netherite armor: one shulker per armor piece, 27 each ---
		loot.add(box(Items.BLACK_SHULKER_BOX, "Netherite Helmets", Formatting.DARK_GRAY,
			fill(() -> maxed(lookup, new ItemStack(Items.NETHERITE_HELMET),
				Enchantments.PROTECTION, Enchantments.UNBREAKING, Enchantments.MENDING,
				Enchantments.RESPIRATION, Enchantments.AQUA_AFFINITY))));
		loot.add(box(Items.BLACK_SHULKER_BOX, "Netherite Chestplates", Formatting.DARK_GRAY,
			fill(() -> maxed(lookup, new ItemStack(Items.NETHERITE_CHESTPLATE),
				Enchantments.PROTECTION, Enchantments.UNBREAKING, Enchantments.MENDING))));
		loot.add(box(Items.BLACK_SHULKER_BOX, "Netherite Leggings", Formatting.DARK_GRAY,
			fill(() -> maxed(lookup, new ItemStack(Items.NETHERITE_LEGGINGS),
				Enchantments.PROTECTION, Enchantments.UNBREAKING, Enchantments.MENDING,
				Enchantments.SWIFT_SNEAK))));
		loot.add(box(Items.BLACK_SHULKER_BOX, "Netherite Boots", Formatting.DARK_GRAY,
			fill(() -> maxed(lookup, new ItemStack(Items.NETHERITE_BOOTS),
				Enchantments.PROTECTION, Enchantments.UNBREAKING, Enchantments.MENDING,
				Enchantments.FEATHER_FALLING, Enchantments.DEPTH_STRIDER, Enchantments.SOUL_SPEED))));

		// --- Netherite sword and tools: one shulker per tool, 27 each ---
		loot.add(box(Items.GRAY_SHULKER_BOX, "Netherite Swords", Formatting.GRAY,
			fill(() -> maxed(lookup, new ItemStack(Items.NETHERITE_SWORD),
				Enchantments.SHARPNESS, Enchantments.FIRE_ASPECT, Enchantments.LOOTING,
				Enchantments.SWEEPING_EDGE, Enchantments.UNBREAKING, Enchantments.MENDING))));
		loot.add(box(Items.GRAY_SHULKER_BOX, "Netherite Pickaxes", Formatting.GRAY,
			fill(() -> maxed(lookup, new ItemStack(Items.NETHERITE_PICKAXE),
				Enchantments.EFFICIENCY, Enchantments.FORTUNE, Enchantments.UNBREAKING, Enchantments.MENDING))));
		loot.add(box(Items.GRAY_SHULKER_BOX, "Netherite Axes", Formatting.GRAY,
			fill(() -> maxed(lookup, new ItemStack(Items.NETHERITE_AXE),
				Enchantments.SHARPNESS, Enchantments.EFFICIENCY, Enchantments.UNBREAKING, Enchantments.MENDING))));

		// --- Shields, cobwebs ---
		loot.add(box(Items.BLUE_SHULKER_BOX, "Shields", Formatting.BLUE,
			fill(() -> maxed(lookup, new ItemStack(Items.SHIELD),
				Enchantments.UNBREAKING, Enchantments.MENDING))));
		loot.add(box(Items.WHITE_SHULKER_BOX, "Cobwebs", Formatting.WHITE,
			fill(() -> new ItemStack(Items.COBWEB, 64))));

		// --- Maces: Density and Breach can't share one mace in vanilla, so one shulker each ---
		loot.add(box(Items.PURPLE_SHULKER_BOX, "Density Maces", Formatting.LIGHT_PURPLE,
			fill(() -> maxed(lookup, new ItemStack(Items.MACE),
				Enchantments.DENSITY, Enchantments.WIND_BURST, Enchantments.FIRE_ASPECT,
				Enchantments.UNBREAKING, Enchantments.MENDING))));
		loot.add(box(Items.MAGENTA_SHULKER_BOX, "Breach Maces", Formatting.DARK_PURPLE,
			fill(() -> maxed(lookup, new ItemStack(Items.MACE),
				Enchantments.BREACH, Enchantments.WIND_BURST, Enchantments.FIRE_ASPECT,
				Enchantments.UNBREAKING, Enchantments.MENDING))));

		// --- Riptide tridents (Riptide excludes Loyalty/Channeling in vanilla) ---
		loot.add(box(Items.CYAN_SHULKER_BOX, "Riptide III Tridents", Formatting.AQUA,
			fill(() -> maxed(lookup, new ItemStack(Items.TRIDENT),
				Enchantments.RIPTIDE, Enchantments.IMPALING, Enchantments.UNBREAKING, Enchantments.MENDING))));

		// --- Elytras ---
		loot.add(box(Items.LIGHT_GRAY_SHULKER_BOX, "Elytras", Formatting.GRAY,
			fill(() -> maxed(lookup, new ItemStack(Items.ELYTRA),
				Enchantments.UNBREAKING, Enchantments.MENDING))));

		// --- Firework rockets: full stacks, flight duration 1 ---
		loot.add(box(Items.GREEN_SHULKER_BOX, "Firework Rockets", Formatting.GREEN,
			fill(() -> {
				ItemStack rockets = new ItemStack(Items.FIREWORK_ROCKET, 64);
				rockets.set(DataComponentTypes.FIREWORKS, new FireworksComponent(1, List.of()));
				return rockets;
			})));

		// --- Breeze rods: full stacks ---
		loot.add(box(Items.LIME_SHULKER_BOX, "Breeze Rods", Formatting.YELLOW,
			fill(() -> new ItemStack(Items.BREEZE_ROD, 64))));

		// --- Totems of undying (they don't stack: 27 singles) ---
		loot.add(box(Items.BROWN_SHULKER_BOX, "Totems of Undying", Formatting.GOLD,
			fill(() -> new ItemStack(Items.TOTEM_OF_UNDYING))));

		// --- Ender pearls: full stacks of 16 ---
		loot.add(box(Items.GREEN_SHULKER_BOX, "Ender Pearls", Formatting.DARK_GREEN,
			fill(() -> new ItemStack(Items.ENDER_PEARL, 16))));

		// --- Netherite spears (1.21.11): same enchants as swords except Sweeping Edge, plus Lunge ---
		loot.add(box(Items.GRAY_SHULKER_BOX, "Netherite Spears", Formatting.DARK_GRAY,
			fill(() -> maxed(lookup, new ItemStack(Items.NETHERITE_SPEAR),
				Enchantments.LUNGE, Enchantments.SHARPNESS, Enchantments.FIRE_ASPECT,
				Enchantments.LOOTING, Enchantments.UNBREAKING, Enchantments.MENDING))));

		return loot;
	}

	private static void give(ServerPlayerEntity player, ItemStack stack) {
		player.getInventory().offerOrDrop(stack);
	}

	/** A single supplier repeated to fill all 27 slots. */
	private static List<ItemStack> fill(Supplier<ItemStack> one) {
		return fill(List.of(one));
	}

	/** Cycles through the suppliers until the shulker's 27 slots are full. */
	private static List<ItemStack> fill(List<Supplier<ItemStack>> suppliers) {
		List<ItemStack> out = new ArrayList<>(27);
		for (int i = 0; i < 27; i++) {
			out.add(suppliers.get(i % suppliers.size()).get());
		}
		return out;
	}

	private static ItemStack box(Item shulker, String name, Formatting color, List<ItemStack> contents) {
		ItemStack box = new ItemStack(shulker);
		box.set(DataComponentTypes.CONTAINER, ContainerComponent.fromStacks(contents));
		box.set(DataComponentTypes.CUSTOM_NAME, Text.literal(name).formatted(color, Formatting.BOLD));
		return box;
	}

	/** Applies each enchantment at its maximum level (ignores vanilla exclusivity rules). */
	@SafeVarargs
	private static ItemStack maxed(RegistryWrapper.WrapperLookup lookup, ItemStack stack,
								   RegistryKey<Enchantment>... keys) {
		for (RegistryKey<Enchantment> key : keys) {
			RegistryEntry<Enchantment> entry = lookup.getOrThrow(RegistryKeys.ENCHANTMENT).getOrThrow(key);
			stack.addEnchantment(entry, entry.value().getMaxLevel());
		}
		return stack;
	}

	private static ItemStack potion(RegistryEntry<Potion> potion) {
		return PotionContentsComponent.createStack(Items.POTION, potion);
	}
}
