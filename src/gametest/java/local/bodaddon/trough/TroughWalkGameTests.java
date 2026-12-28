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
}
