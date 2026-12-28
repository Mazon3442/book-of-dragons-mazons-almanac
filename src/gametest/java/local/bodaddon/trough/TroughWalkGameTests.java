package local.bodaddon.trough;

import java.util.UUID;

import net.magister.bookofdragons.entity.ModEntities;
import local.bodaddon.dragon.Dragons;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.magister.liberanimalium.chassis.component.command.Stance;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("bodaddon")
@PrefixGameTestTemplate(false)
public final class TroughWalkGameTests {
    /** Walking a sleeping dragon would cost it its rest; it is fed in place instead, like one told to stay. */
    @GameTest(template = "empty")
    public static void troughLetsSleepingDragonsLie(GameTestHelper helper) {
        FaunaCreature dragon = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 2, 2, 2);
        net.magister.liberanimalium.core.Poses.of(dragon).set(net.magister.liberanimalium.core.PoseFlag.SLEEPING, true);
        helper.assertTrue(Dragons.asleep(dragon), "The test needs a sleeping dragon");
        helper.assertFalse(FeedingTroughBlockEntity.mayWalk(dragon), "A sleeping dragon must not be walked to the trough");
        net.magister.liberanimalium.core.Poses.of(dragon).set(net.magister.liberanimalium.core.PoseFlag.SLEEPING, false);
        helper.assertTrue(FeedingTroughBlockEntity.mayWalk(dragon), "Once awake it may be lured again");
        helper.succeed();
    }

    /** After a restart the trough ticks before its chunk's entities are back: it must not take the food it set out for eaten. */
    @GameTest(template = "empty")
    public static void troughWaitsForItsFoodToLoad(GameTestHelper helper) {
        var level = helper.getLevel();
        var far = helper.absolutePos(new net.minecraft.core.BlockPos(2, 2, 2)).offset(4000, 0, 4000);
        level.getChunk(far);   // blocks only: nothing keeps this chunk's entities loaded
        var state = local.bodaddon.ModBlocks.FEEDING_TROUGH.get().defaultBlockState();
        var trough = new FeedingTroughBlockEntity(far, state);
        trough.setLevel(level);
        var tag = new net.minecraft.nbt.CompoundTag();
        tag.putUUID("Lure", UUID.randomUUID());
        trough.loadWithComponents(tag, level.registryAccess());
        helper.assertFalse(level.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.asLong(far)), "The test needs a chunk without its entities");
        helper.onEachTick(() -> FeedingTroughBlockEntity.serverTick(level, far, state, trough));
        helper.runAfterDelay(30, () -> {
            helper.assertTrue(trough.saveWithoutMetadata(level.registryAccess()).hasUUID("Lure"), "The trough must still remember its food");
            helper.succeed();
        });
    }

    /** The trough only walks wild dragons and tamed ones left free: never one told to stay or follow its owner. */
    @GameTest(template = "empty")
    public static void troughNeverPullsADragonOffItsOrders(GameTestHelper helper) {
        FaunaCreature dragon = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 2, 2, 2);
        helper.assertTrue(FeedingTroughBlockEntity.mayWalk(dragon), "A wild dragon may be lured");
        Dragons.adopt(dragon, UUID.randomUUID());
        var command = net.magister.liberanimalium.body.keeping.Orders.of(dragon);
        command.setCommandForced(Stance.FOLLOW, Stance.FOLLOW.defaultModifier());
        helper.assertFalse(FeedingTroughBlockEntity.mayWalk(dragon), "A dragon following its owner is fed in place");
        command.setCommandForced(Stance.STAY, Stance.STAY.defaultModifier());
        helper.assertFalse(FeedingTroughBlockEntity.mayWalk(dragon), "A dragon told to stay is fed in place");
        helper.succeed();
    }

    // The tests below run in batches of their own and empty their trough when done: an ordinary trough reaches 16 blocks, into
    // neighbouring tests.

    /** A dragon that may walk but never arrives is fed until it is full, not one meal per lure. */
    @GameTest(template = "empty", timeoutTicks = 700, batch = "trough_fill")
    public static void troughFillsADragonThatNeverArrives(GameTestHelper helper) {
        var trough = stocked(helper);
        FaunaCreature dragon = hungry(helper);
        helper.assertTrue(FeedingTroughBlockEntity.mayWalk(dragon), "The test needs a dragon the trough waits for");
        helper.succeedWhen(() -> {
            helper.assertTrue(Dragons.needs(dragon).getFoodLevel() >= 95, "Fed until full: " + Dragons.needs(dragon).getFoodLevel());
            helper.assertTrue(trough.storedCount() < 64 && trough.storedCount() > 40, "For a sensible number of meals: " + trough.storedCount());
            cleanUp(trough, dragon);
        });
    }

    /** When another dragon keeps eating the food set out, one told to stay must still be fed. */
    @GameTest(template = "empty", timeoutTicks = 300, batch = "trough_posted")
    public static void troughFeedsAPostedDragonWhileOthersEat(GameTestHelper helper) {
        var trough = stocked(helper);
        FaunaCreature dragon = hungry(helper);
        net.magister.liberanimalium.body.keeping.Orders.of(dragon).setCommandForced(Stance.STAY, Stance.STAY.defaultModifier());
        helper.onEachTick(() -> {
            var item = lure(helper, trough);
            if (item != null) item.discard();   // as when another dragon has eaten it
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(Dragons.needs(dragon).getFoodLevel() >= 95, "A dragon at its post is fed too: " + Dragons.needs(dragon).getFoodLevel());
            cleanUp(trough, dragon);
        });
    }

    /** A dragon at the trough eats the food set out with its own animation, gains from it and stays its owner's. */
    @GameTest(template = "empty", timeoutTicks = 390, batch = "trough_eat")
    public static void dragonAtTheTroughEatsNormally(GameTestHelper helper) {
        var level = helper.getLevel();
        var trough = stocked(helper);
        FaunaCreature dragon = helper.spawn(ModEntities.TERRIBLE_TERROR.get(), 3, 2, 5);
        // helper.spawn skips this, which leaves every stat at 0.
        dragon.finalizeSpawn(level, level.getCurrentDifficultyAt(dragon.blockPosition()), net.minecraft.world.entity.MobSpawnType.SPAWN_EGG, null);
        UUID owner = UUID.randomUUID();
        Dragons.adopt(dragon, owner);
        Dragons.needs(dragon).setFoodLevel(40);
        var spot = dragon.position();
        boolean[] ate = new boolean[1];
        helper.onEachTick(() -> {
            ate[0] |= Dragons.isEating(dragon);
            if (!Dragons.isEating(dragon)) dragon.setPos(spot);   // it would wander off by itself before the food is out
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(ate[0], "It eats with its own animation");
            helper.assertTrue(Dragons.needs(dragon).getFoodLevel() > 45, "The meal counts: " + Dragons.needs(dragon).getFoodLevel());
            helper.assertTrue(dragon.isTame() && owner.equals(Dragons.ownerId(dragon)), "Eating leaves it tamed by its owner");
            cleanUp(trough, dragon);
        });
    }

    /** A tamed, hungry dragon left free that never moves by itself. */
    private static FaunaCreature hungry(GameTestHelper helper) {
        FaunaCreature dragon = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 6, 2, 6);
        Dragons.adopt(dragon, UUID.randomUUID());
        Dragons.needs(dragon).setFoodLevel(20);
        return dragon;
    }

    private static void cleanUp(FeedingTroughBlockEntity trough, FaunaCreature dragon) {
        trough.clearContent();
        dragon.discard();
    }

    /** A trough holding 64 raw cod. */
    private static FeedingTroughBlockEntity stocked(GameTestHelper helper) {
        var level = helper.getLevel();
        var foot = helper.absolutePos(new net.minecraft.core.BlockPos(3, 2, 3));
        var facing = net.minecraft.core.Direction.NORTH;
        var base = local.bodaddon.ModBlocks.FEEDING_TROUGH.get().defaultBlockState()
            .setValue(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING, facing);
        level.setBlock(foot, base, 3);
        level.setBlock(foot.relative(facing.getClockWise()),
            base.setValue(FeedingTroughBlock.PART, net.minecraft.world.level.block.state.properties.BedPart.HEAD), 3);
        var trough = (FeedingTroughBlockEntity) level.getBlockEntity(foot);
        trough.setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COD, 64));
        return trough;
    }

    private static net.minecraft.world.entity.Entity lure(GameTestHelper helper, FeedingTroughBlockEntity trough) {
        var tag = trough.saveWithoutMetadata(helper.getLevel().registryAccess());
        return tag.hasUUID("Lure") ? helper.getLevel().getEntity(tag.getUUID("Lure")) : null;
    }

    /** Breaking a trough while food is set out must leave that food for the player, and not a copy of it. */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "trough_break")
    public static void foodSetOutCanBePickedUpAfterTheTroughIsBroken(GameTestHelper helper) {
        var level = helper.getLevel();
        var trough = stocked(helper);
        FaunaCreature dragon = hungry(helper);
        boolean[] broken = new boolean[1];
        helper.succeedWhen(() -> {
            var food = (net.minecraft.world.entity.item.ItemEntity) lure(helper, trough);
            helper.assertTrue(broken[0] || food != null, "The trough sets food out");
            if (broken[0]) return;
            helper.assertTrue(food.hasPickUpDelay(), "Nobody can take the food while the trough offers it");
            broken[0] = true;
            level.destroyBlock(trough.getBlockPos(), true);
            var player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
            helper.assertTrue(food.isAlive() && !food.hasPickUpDelay(), "The food becomes an ordinary item");
            food.playerTouch(player);
            helper.assertTrue(!food.isAlive() && player.getInventory().countItem(net.minecraft.world.item.Items.COD) == 1, "The player picks it up");
            int dropped = 0;
            for (var item : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(trough.getBlockPos()).inflate(3))) {
                if (item.getItem().is(net.minecraft.world.item.Items.COD)) dropped += item.getItem().getCount();
                item.discard();
            }
            helper.assertTrue(dropped == 63, "The other 63 fish drop too: " + dropped);
            dragon.discard();
        });
    }
}
