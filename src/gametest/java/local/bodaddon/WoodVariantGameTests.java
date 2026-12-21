package local.bodaddon;

import java.util.ArrayList;
import java.util.List;

import local.bodaddon.stable.StableSignBlock;
import local.bodaddon.stable.StableSignBlockEntity;
import local.bodaddon.trough.FeedingTroughBlock;
import local.bodaddon.trough.FeedingTroughBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Every wood's Stable Sign, Stable Plate and Feeding Trough: crafted from that wood, placed as that wood, dropped as that wood. */
@GameTestHolder("bodaddon")
@PrefixGameTestTemplate(false)
public final class WoodVariantGameTests {

    /** Spruce keeps the ids worlds already have; the other woods are prefixed. */
    @GameTest(template = "empty")
    public static void spruceKeepsTheOriginalIds(GameTestHelper helper) {
        helper.assertTrue(id(ModBlocks.STABLE_SIGNS.get(Wood.SPRUCE).get()).equals("stable_sign"), "Spruce sign is stable_sign");
        helper.assertTrue(id(ModItems.STABLE_PLATES.get(Wood.SPRUCE).get()).equals("stable_plate"), "Spruce plate is stable_plate");
        helper.assertTrue(id(ModBlocks.FEEDING_TROUGHS.get(Wood.SPRUCE).get()).equals("feeding_trough"), "Spruce trough is feeding_trough");
        helper.assertTrue(id(ModBlocks.FEEDING_TROUGHS.get(Wood.DARK_OAK).get()).equals("dark_oak_feeding_trough"), "Other woods are prefixed");
        helper.succeed();
    }

    /** Each wood's slabs make only that wood's trough, and its planks only that wood's plate. */
    @GameTest(template = "empty")
    public static void eachWoodCraftsItsOwnVariant(GameTestHelper helper) {
        var level = helper.getLevel();
        var recipes = level.getRecipeManager();
        List<String> wrong = new ArrayList<>();
        for (Wood wood : Wood.values()) {
            Item slab = BuiltInRegistries.ITEM.get(ResourceLocation.withDefaultNamespace(wood.getSerializedName() + "_slab"));
            Item planks = wood.planks().asItem();
            CraftingInput trough = grid(3, slab, null, slab, slab, slab, slab, Items.STICK, null, Items.STICK);
            CraftingInput plate = grid(3, Items.IRON_INGOT, planks, Items.IRON_INGOT, Items.IRON_INGOT, Items.LEATHER, Items.IRON_INGOT);
            check(wood + " trough", recipes.getRecipesFor(RecipeType.CRAFTING, trough, level).stream()
                .map(r -> r.value().assemble(trough, level.registryAccess())).toList(), ModBlocks.FEEDING_TROUGH_ITEMS.get(wood).get(), wrong);
            check(wood + " plate", recipes.getRecipesFor(RecipeType.CRAFTING, plate, level).stream()
                .map(r -> r.value().assemble(plate, level.registryAccess())).toList(), ModItems.STABLE_PLATES.get(wood).get(), wrong);
        }
        helper.assertTrue(wrong.isEmpty(), "Recipes: " + wrong);
        helper.succeed();
    }

    /** Every wood's sign and trough holds its block entity, and breaking it drops that wood's plate or trough. */
    @GameTest(template = "empty")
    public static void eachWoodPlacesAndDropsItsOwnVariant(GameTestHelper helper) {
        var level = helper.getLevel();
        List<String> wrong = new ArrayList<>();
        for (Wood wood : Wood.values()) {
            StableSignBlock signBlock = ModBlocks.STABLE_SIGNS.get(wood).get();
            FeedingTroughBlock troughBlock = ModBlocks.FEEDING_TROUGHS.get(wood).get();
            if (signBlock.wood() != wood || troughBlock.wood() != wood) wrong.add(wood + " block knows the wrong wood");
            if (ModItems.STABLE_PLATES.get(wood).get().getBlock() != signBlock) wrong.add(wood + " plate places another sign");

            BlockPos sign = helper.absolutePos(new BlockPos(1, 2, 1));
            level.setBlock(sign, signBlock.defaultBlockState().setValue(StableSignBlock.MOUNT, StableSignBlock.Mount.FLOOR), 3);
            if (!(level.getBlockEntity(sign) instanceof StableSignBlockEntity)) wrong.add(wood + " sign has no block entity");
            List<ItemStack> signDrops = Block.getDrops(level.getBlockState(sign), level, sign, level.getBlockEntity(sign));
            check(wood + " sign drop", signDrops, ModItems.STABLE_PLATES.get(wood).get(), wrong);

            BlockPos foot = helper.absolutePos(new BlockPos(3, 2, 3));
            var base = troughBlock.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.NORTH);
            BlockPos headPos = foot.relative(Direction.NORTH.getClockWise());
            level.setBlock(foot, base, 3);
            level.setBlock(headPos, base.setValue(FeedingTroughBlock.PART, BedPart.HEAD), 3);
            if (!(level.getBlockEntity(foot) instanceof FeedingTroughBlockEntity)) wrong.add(wood + " trough has no block entity");
            check(wood + " trough drop", Block.getDrops(level.getBlockState(headPos), level, headPos, level.getBlockEntity(headPos)),
                ModBlocks.FEEDING_TROUGH_ITEMS.get(wood).get(), wrong);
            if (!Block.getDrops(level.getBlockState(foot), level, foot, level.getBlockEntity(foot)).isEmpty()) {
                wrong.add(wood + " trough foot drops something too");
            }
            level.removeBlock(sign, false);
            level.removeBlock(headPos, false);
            level.removeBlock(foot, false);
        }
        helper.assertTrue(wrong.isEmpty(), "Variants: " + wrong);
        helper.succeed();
    }

    private static void check(String what, List<ItemStack> results, ItemLike expected, List<String> wrong) {
        if (results.size() != 1 || !results.get(0).is(expected.asItem())) {
            wrong.add(what + " gave " + results.stream().map(s -> s.getCount() + " " + id(s.getItem())).toList());
        }
    }

    private static CraftingInput grid(int width, Item... cells) {
        List<ItemStack> stacks = new ArrayList<>();
        for (Item item : cells) stacks.add(item == null ? ItemStack.EMPTY : new ItemStack(item));
        return CraftingInput.of(width, cells.length / width, stacks);
    }

    private static String id(Block block) { return BuiltInRegistries.BLOCK.getKey(block).getPath(); }
    private static String id(Item item) { return BuiltInRegistries.ITEM.getKey(item).getPath(); }
}
