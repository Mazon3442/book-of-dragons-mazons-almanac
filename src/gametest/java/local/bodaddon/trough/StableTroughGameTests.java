package local.bodaddon.trough;

import java.util.List;
import java.util.UUID;

import local.bodaddon.ModBlocks;
import local.bodaddon.ModItems;
import local.bodaddon.compat.BeyondTheBond;
import local.bodaddon.stable.PlateData;
import local.bodaddon.stable.StableEvents;
import net.magister.bookofdragons.entity.ModEntities;
import local.bodaddon.dragon.Dragons;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.magister.liberanimalium.roost.RoostBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** A Feeding Trough linked to a stable, and the stable roster on the Stable Sign. */
@GameTestHolder("bodaddon")
@PrefixGameTestTemplate(false)
public final class StableTroughGameTests {

    /** The plate links a trough from either half without being used up, a second use unlinks it, and a far trough is refused. */
    @GameTest(template = "empty")
    public static void plateLinksAndUnlinksATrough(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos roost = roost(helper, new BlockPos(2, 2, 2));
        FeedingTroughBlockEntity trough = trough(helper, new BlockPos(5, 2, 5));
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        ItemStack plate = linkedPlate(roost, level.dimension().location().toString());
        BlockPos head = trough.getBlockPos().relative(Direction.NORTH.getClockWise());

        use(player, plate, head);
        helper.assertTrue(roost.equals(trough.stableRoost()), "Using the plate on the trough's other half links it");
        helper.assertTrue(plate.getCount() == 1, "The plate is not used up");
        use(player, plate, trough.getBlockPos());
        helper.assertTrue(trough.stableRoost() == null, "Using it again unlinks the trough");

        use(player, new ItemStack(ModItems.STABLE_PLATE.get()), trough.getBlockPos());
        helper.assertTrue(trough.stableRoost() == null, "An unlinked plate links nothing");
        use(player, linkedPlate(roost.offset(200, 0, 0), level.dimension().location().toString()), trough.getBlockPos());
        helper.assertTrue(trough.stableRoost() == null, "A trough too far from the roost is refused");
        helper.succeed();
    }

    /** A linked trough feeds only the roost's own dragons; unlinked, or once the roost is broken, it feeds every dragon again. */
    @GameTest(template = "empty")
    public static void linkedTroughServesOnlyItsStablesDragons(GameTestHelper helper) {
        var level = helper.getLevel();
        UUID owner = UUID.randomUUID();
        BlockPos roost = roost(helper, new BlockPos(2, 2, 2));
        FeedingTroughBlockEntity trough = trough(helper, new BlockPos(5, 2, 5));
        FaunaCreature resident = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 4, 2, 3);
        FaunaCreature visitor = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 6, 2, 3);
        FaunaCreature wild = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 6, 2, 7);
        Dragons.adopt(resident, owner);
        Dragons.adopt(visitor, owner);
        assign(level, roost, owner, resident, helper);
        var state = trough.getBlockState();

        helper.assertTrue(trough.served(level, state).containsAll(List.of(resident, visitor, wild)), "An ordinary trough feeds everyone in reach");
        trough.linkStable(roost);
        helper.assertTrue(trough.served(level, state).equals(List.of(resident)),
            "A stable's trough feeds only the roost's own dragons: " + trough.served(level, state));
        helper.assertTrue(keys(trough.status(level)).contains("bodaddon.trough.status.stable"), "Its status says which stable it serves");

        level.removeBlock(roost, false);
        helper.assertTrue(trough.served(level, state).containsAll(List.of(resident, visitor, wild)) && trough.stableRoost() == null,
            "Once the roost is broken the trough is an ordinary one again");
        helper.succeed();
    }

    /** The roster shows each held dragon's needs and any grudge, the stable's troughs, and comfort only with Beyond the Bond. */
    @GameTest(template = "empty")
    public static void stableRosterShowsNeedsGrudgesAndTroughs(GameTestHelper helper) {
        var level = helper.getLevel();
        UUID owner = UUID.randomUUID();
        BlockPos sign = helper.absolutePos(new BlockPos(1, 2, 1));
        BlockPos roost = roost(helper, new BlockPos(2, 2, 2));
        FeedingTroughBlockEntity trough = trough(helper, new BlockPos(5, 2, 5));
        var plates = PlateData.get(level);
        try {
            plates.put(sign, roost);
            FaunaCreature dragon = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 4, 2, 3);
            Dragons.adopt(dragon, owner);
            Dragons.needs(dragon).setFoodLevel(100);
            assign(level, roost, owner, dragon, helper);

            List<Component> lines = StableEvents.status(level, sign, "Home");
            Component line = lines.stream().filter(l -> key(l).startsWith("bodaddon.stable.status.dragon.")).findFirst().orElseThrow();
            List<String> details = line.getSiblings().stream().map(StableTroughGameTests::key).toList();
            helper.assertTrue(details.containsAll(List.of("bodaddon.stable.roster.food", "bodaddon.stable.roster.health")),
                "Each dragon shows its food and health: " + details);
            helper.assertTrue(keys(lines).contains("bodaddon.stable.status.no_trough"), "A stable without a trough says how to link one");

            var social = Dragons.mind(dragon).knowledge().social();
            social.angerTo(owner, 0.7F, social.remembered(owner).ritual());
            trough.linkStable(roost);
            lines = StableEvents.status(level, sign, "Home");
            line = lines.stream().filter(l -> key(l).startsWith("bodaddon.stable.status.dragon.")).findFirst().orElseThrow();
            helper.assertTrue(line.getSiblings().stream().map(StableTroughGameTests::key).toList().contains("bodaddon.stable.roster.angry"),
                "A dragon angry with its owner is flagged");
            helper.assertTrue(keys(lines).contains("bodaddon.stable.status.trough"), "The linked trough is listed");

            local.bodaddon.BodAddon.LOGGER.info("Stable roster test: Beyond the Bond comfort reads {}", BeyondTheBond.comfort(dragon));
            helper.assertTrue((BeyondTheBond.comfort(dragon) != null) == BeyondTheBond.loaded(),
                "Comfort is read only when Beyond the Bond is installed (installed: " + BeyondTheBond.loaded() + ")");
            if (!BeyondTheBond.loaded()) {
                helper.assertFalse(keys(lines).stream().anyMatch(k -> k.startsWith("bodaddon.stable.comfort.")),
                    "Without Beyond the Bond there are no comfort lines");
            }
        } finally {
            plates.removeSign(sign);
        }
        helper.succeed();
    }

    private static BlockPos roost(GameTestHelper helper, BlockPos relative) {
        BlockPos pos = helper.absolutePos(relative);
        helper.getLevel().setBlock(pos, BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("bookofdragons", "roost_controller"))
            .defaultBlockState(), 3);
        return pos;
    }

    private static FeedingTroughBlockEntity trough(GameTestHelper helper, BlockPos relative) {
        var level = helper.getLevel();
        BlockPos foot = helper.absolutePos(relative);
        var base = ModBlocks.FEEDING_TROUGH.get().defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.NORTH);
        level.setBlock(foot, base, 3);
        level.setBlock(foot.relative(Direction.NORTH.getClockWise()), base.setValue(FeedingTroughBlock.PART, BedPart.HEAD), 3);
        return (FeedingTroughBlockEntity) level.getBlockEntity(foot);
    }

    private static void assign(net.minecraft.server.level.ServerLevel level, BlockPos roost, UUID owner, FaunaCreature dragon, GameTestHelper helper) {
        var roostEntity = (RoostBlockEntity) level.getBlockEntity(roost);
        roostEntity.setPlacedBy(owner);
        String refusal = roostEntity.assign(dragon);
        helper.assertTrue(refusal == null, "The dragon is assigned to the roost: " + refusal);
    }

    private static ItemStack linkedPlate(BlockPos roost, String dimension) {
        ItemStack plate = new ItemStack(ModItems.STABLE_PLATE.get());
        CompoundTag tag = new CompoundTag();
        tag.putLong("Roost", roost.asLong());
        tag.putString("Dim", dimension);
        plate.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return plate;
    }

    private static void use(Player player, ItemStack plate, BlockPos pos) {
        player.setItemInHand(InteractionHand.MAIN_HAND, plate);
        plate.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, new BlockHitResult(pos.getCenter(), Direction.UP, pos, false)));
    }

    private static String key(Component line) {
        return line.getContents() instanceof TranslatableContents t ? t.getKey() : "";
    }

    private static List<String> keys(List<Component> lines) {
        return lines.stream().map(StableTroughGameTests::key).toList();
    }
}
