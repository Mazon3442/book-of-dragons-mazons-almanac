package local.bodaddon.trough;

import java.util.UUID;

import net.magister.bookofdragons.entity.ModEntities;
import net.magister.bookofdragons.entity.base.dragon.DragonBase;
import net.magister.liberanimalium.chassis.component.CommandComponent;
import net.magister.liberanimalium.chassis.component.command.Stance;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("bodaddon")
@PrefixGameTestTemplate(false)
public final class TroughWalkGameTests {
    /** The trough only walks wild dragons and tamed ones left free: never one told to stay or follow its owner. */
    @GameTest(template = "empty")
    public static void troughNeverPullsADragonOffItsOrders(GameTestHelper helper) {
        DragonBase dragon = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 2, 2, 2);
        helper.assertTrue(FeedingTroughBlockEntity.mayWalk(dragon), "A wild dragon may be lured");
        dragon.adopt(UUID.randomUUID());
        var command = dragon.componentRegistry.get(CommandComponent.class);
        command.setCommandForced(Stance.FOLLOW, Stance.FOLLOW.defaultModifier());
        helper.assertFalse(FeedingTroughBlockEntity.mayWalk(dragon), "A dragon following its owner is fed in place");
        command.setCommandForced(Stance.STAY, Stance.STAY.defaultModifier());
        helper.assertFalse(FeedingTroughBlockEntity.mayWalk(dragon), "A dragon told to stay is fed in place");
        helper.succeed();
    }
}
