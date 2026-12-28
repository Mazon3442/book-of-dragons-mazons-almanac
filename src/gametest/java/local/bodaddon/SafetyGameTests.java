package local.bodaddon;

import java.util.UUID;

import local.bodaddon.dragon.MakingPeace;
import local.bodaddon.stable.PlateData;
import local.bodaddon.stable.StableEvents;
import net.magister.bookofdragons.entity.ModEntities;
import local.bodaddon.dragon.Dragons;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.magister.liberanimalium.chassis.component.command.Stance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The protections that keep the Almanac from harming a world or turning dragons against their owners. */
@GameTestHolder("bodaddon")
@PrefixGameTestTemplate(false)
public final class SafetyGameTests {
    /** Recomputing stats after a rating change sets health, which must never bring back a dragon that is dying. */
    @GameTest(template = "empty")
    public static void changingRatingsDoesNotReviveADyingDragon(GameTestHelper helper) {
        var dragon = helper.spawnWithNoFreeWill(net.magister.bookofdragons.entity.ModEntities.TERRIBLE_TERROR.get(), 2, 2, 2);
        dragon.setHealth(0.0F);
        BodAddonConfig.refreshDragons(helper.getLevel().getServer());
        helper.assertTrue(dragon.getHealth() == 0.0F, "A dying dragon must stay dying, not come back with " + dragon.getHealth() + " health");
        helper.succeed();
    }

    private static final Safeguard.Feature TEST_FEATURE = Safeguard.Feature.REPELLENT;

    /** A feature that throws, as one would after an engine update removed a method, is switched off instead of crashing. */
    @GameTest(template = "empty")
    public static void safeguardSwitchesOffABrokenFeature(GameTestHelper helper) {
        try {
            Safeguard.run(TEST_FEATURE, () -> { throw new NoSuchMethodError("removed by an engine update"); });
            helper.assertFalse(Safeguard.isOn(TEST_FEATURE), "A feature that threw is switched off");
            boolean[] ran = new boolean[2];
            Safeguard.run(TEST_FEATURE, () -> ran[0] = true, () -> ran[1] = true);
            helper.assertTrue(!ran[0] && ran[1], "Once off, the feature no longer runs, and its clean-up does");
            helper.assertTrue(Safeguard.call(TEST_FEATURE, () -> 1, 7) == 7, "Once off, a call gives the fallback");
            helper.assertTrue(Safeguard.isOn(Safeguard.Feature.STABLE_PLATE), "Other features keep running");
        } finally {
            Safeguard.resetForTests();
        }
        helper.succeed();
    }

    /** If the Stable Plate is switched off while it holds a dragon, the dragon is handed back to the engine, not left pinned. */
    @GameTest(template = "empty")
    public static void stablePlateLetsGoIfItIsSwitchedOff(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos sign = helper.absolutePos(new BlockPos(4, 2, 4));
        BlockPos roost = sign.offset(3, 0, 0);
        var plates = PlateData.get(level);
        try {
            level.setBlock(roost, BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("bookofdragons", "roost_controller"))
                .defaultBlockState(), 3);
            plates.put(sign, roost);
            FaunaCreature dragon = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 4, 2, 4);
            UUID owner = UUID.randomUUID();
            Dragons.adopt(dragon, owner);
            Dragons.needs(dragon).setFoodLevel(100);
            net.magister.liberanimalium.body.keeping.Orders.of(dragon).setCommandForced(Stance.STAY, Stance.STAY.defaultModifier());
            var roostEntity = (net.magister.liberanimalium.roost.RoostBlockEntity) level.getBlockEntity(roost);
            roostEntity.setPlacedBy(owner);
            roostEntity.assign(dragon);
            var obedience = Dragons.mind(dragon).knowledge().obedience();
            holdCheck(dragon);
            helper.assertTrue(obedience.compliance() == 1.0F, "The dragon is held before the plate breaks");

            Safeguard.run(Safeguard.Feature.STABLE_PLATE, () -> { throw new NoSuchMethodError("test"); });
            holdCheck(dragon);
            helper.assertTrue(!StableEvents.wasHeld(dragon.getPersistentData()) && StatusGameTests.released(obedience)
                && Float.isFinite(obedience.compliance()), "Its next check hands it back to the engine, with no NaN");
        } finally {
            plates.removeSign(sign);
            Safeguard.resetForTests();
        }
        helper.succeed();
    }

    /**
     * The engine's anger setter also writes the taming flag, so clearing a grudge the naive way could untame a dragon. Making
     * peace must clear anger and fear toward the owner and leave the dragon tamed.
     */
    @GameTest(template = "empty")
    public static void makingPeaceClearsAGrudgeAndKeepsTheDragonTamed(GameTestHelper helper) {
        FaunaCreature dragon = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 2, 2, 2);
        UUID owner = UUID.randomUUID();
        Dragons.adopt(dragon, owner);
        holdGrudge(dragon, owner, 0.8F, 0.5F);
        helper.assertTrue(dragon.isTame(), "Holding a grudge does not untame it");

        helper.assertTrue(MakingPeace.soothe(dragon, owner, 1.0F), "There was a grudge to ease");
        var opinion = Dragons.mind(dragon).knowledge().social().remembered(owner);
        helper.assertTrue(opinion.anger() <= 0 && opinion.fear() <= 0, "Anger and fear are gone: " + opinion);
        helper.assertTrue(dragon.isTame() && owner.equals(Dragons.ownerId(dragon)), "The dragon is still tamed by its owner");
        helper.assertFalse(MakingPeace.soothe(dragon, owner, 1.0F), "Nothing is left to ease");
        helper.succeed();
    }

    /** Dragons the old Stable Plate or Sagefruit touched get one amnesty toward their owner; others are left as they are. */
    @GameTest(template = "empty")
    public static void amnestyOnlyForDragonsTheOldBugsTouched(GameTestHelper helper) {
        UUID owner = UUID.randomUUID();
        FaunaCreature touched = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 2, 2, 2);
        FaunaCreature untouched = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 6, 2, 6);
        for (FaunaCreature dragon : new FaunaCreature[] {touched, untouched}) {
            Dragons.adopt(dragon, owner);
            holdGrudge(dragon, owner, 0.7F, 0.0F);
        }
        ListTag friends = new ListTag();
        friends.add(NbtUtils.createUUID(UUID.randomUUID()));
        touched.getPersistentData().put("bodaddon_friends", friends);

        peaceCheck(touched);
        peaceCheck(untouched);
        helper.assertTrue(Dragons.mind(touched).knowledge().social().remembered(owner).anger() <= 0 && touched.isTame(),
            "A dragon Sagefruit touched forgives its owner and stays tamed");
        helper.assertTrue(Dragons.mind(untouched).knowledge().social().remembered(owner).anger() > 0.5F,
            "A dragon the old bugs never touched keeps its own feelings");

        holdGrudge(touched, owner, 0.7F, 0.0F);
        peaceCheck(touched);
        helper.assertTrue(Dragons.mind(touched).knowledge().social().remembered(owner).anger() > 0.5F, "The amnesty happens only once");
        helper.succeed();
    }

    /** A treat eases a grudge a little each time, and still works at full bond while there is a grudge to ease. */
    @GameTest(template = "empty")
    public static void treatsEaseAGrudgeEvenAtFullBond(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        FaunaCreature dragon = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 2, 2, 2);
        Dragons.adopt(dragon, player.getUUID());
        Dragons.setBond(dragon, player.getUUID(), 1000);
        holdGrudge(dragon, player.getUUID(), 0.5F, 0.0F);
        ItemStack treats = new ItemStack(ModItems.DRAGON_TREAT.get(), 4);

        helper.assertTrue(treats.getItem().interactLivingEntity(treats, player, dragon, InteractionHand.MAIN_HAND).consumesAction(),
            "A treat is accepted at full bond while the dragon is upset");
        float anger = Dragons.mind(dragon).knowledge().social().remembered(player.getUUID()).anger();
        helper.assertTrue(Math.abs(anger - 0.25F) < 0.01F, "One treat eases a quarter: " + anger);
        treats.getItem().interactLivingEntity(treats, player, dragon, InteractionHand.MAIN_HAND);
        helper.assertTrue(!treats.getItem().interactLivingEntity(treats, player, dragon, InteractionHand.MAIN_HAND).consumesAction(),
            "Once calm and at full bond, treats are refused again");
        helper.assertTrue(treats.getCount() == 2 && dragon.isTame(), "Only the two useful treats were eaten, and it is still tamed");
        helper.succeed();
    }

    /** Sets anger and fear toward {@code who}, keeping the taming flag as it is. */
    private static void holdGrudge(FaunaCreature dragon, UUID who, float anger, float fear) {
        var social = Dragons.mind(dragon).knowledge().social();
        social.angerTo(who, anger, social.remembered(who).ritual());
        social.fearTo(who, fear);
    }

    private static void peaceCheck(FaunaCreature dragon) {
        dragon.tickCount += Math.floorMod(-(dragon.tickCount + dragon.getId()), 20);
        MakingPeace.onTick(new EntityTickEvent.Post(dragon));
        dragon.tickCount += 20;
    }

    private static void holdCheck(FaunaCreature dragon) {
        dragon.tickCount += Math.floorMod(-(dragon.tickCount + dragon.getId()), 20);
        StableEvents.onTick(new EntityTickEvent.Post(dragon));
        dragon.tickCount += 20;
    }
}
