package local.bodaddon.dragon;

import java.util.UUID;

import net.magister.bookofdragons.entity.ModEntities;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Dragons the Stable Plate broke before 0.6.3 carry NaN in what their minds save. The repair must mend them without untaming
 * them or costing their bond. (The stable soak, {@code gradlew runStableSoak}, checks that a mended dragon sleeps again.)
 */
@GameTestHolder("bodaddon")
@PrefixGameTestTemplate(false)
public final class MindRepairGameTests {

    @GameTest(template = "empty")
    public static void liveComplianceIsRepairedBeforeAiEvenBetweenScans(GameTestHelper helper) {
        FaunaCreature dragon = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 2, 2, 2);
        UUID owner = UUID.randomUUID();
        Dragons.adopt(dragon, owner);
        var mind = Dragons.mind(dragon);
        var social = mind.knowledge().social();
        social.angerTo(owner, 0.0F, true);
        social.rite(owner, 0.3F);
        social.seedBond(owner, 400.0F);
        var before = social.remembered(owner);
        dragon.tickCount = 100 + Math.floorMod(1 - dragon.getId() - 100, 600);
        mind.forceComply(Float.NaN);
        helper.assertTrue(MindRepair.broken(dragon), "Live compliance alone triggers repair");
        MindRepair.onTick(new EntityTickEvent.Pre(dragon));
        var obedience = mind.knowledge().obedience();
        helper.assertTrue(!MindRepair.broken(dragon), "No NaN reaches the next AI update");
        helper.assertTrue(before.equals(social.remembered(owner)), "The valid owner opinion is unchanged");
        obedience.integrate(100, 400, 1, 1, 0, 1, 0, 0, 1, false, 0);
        helper.assertTrue(obedience.compliance() > 0, "The engine can still compute compliance after repair");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void savedNanIsMendedAndTamingAndBondAreKept(GameTestHelper helper) {
        FaunaCreature dragon = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 2, 2, 2);
        UUID owner = UUID.randomUUID();
        Dragons.adopt(dragon, owner);
        var mind = Dragons.mind(dragon);
        var social = mind.knowledge().social();
        social.angerTo(owner, 0.0F, true);   // the taming flag, as the taming ritual leaves it
        social.rite(owner, 0.3F);
        social.seedBond(owner, 400.0F);
        var before = social.remembered(owner);
        helper.assertTrue(before.ritual() && before.bond() > 0, "The owner row is tamed and bonded to start with: " + before);
        helper.assertTrue(before.familiarity() > 0 && before.like() > 0, "It knows and likes its owner: " + before);
        helper.assertTrue(!MindRepair.broken(dragon) && MindRepair.repair(dragon) == 0, "A healthy dragon is left alone");

        // What a broken dragon looks like on disk: NaN liking, fear and anger toward its owner.
        CompoundTag saved = new CompoundTag();
        mind.save(saved);
        ListTag rows = saved.getList("Social", 10);
        boolean found = false;
        for (int i = 0; i < rows.size(); i++) {
            CompoundTag row = rows.getCompound(i);
            if (row.hasUUID("Id") && row.getUUID("Id").equals(owner)) {
                row.putFloat("L", Float.NaN);
                row.putFloat("F", Float.NaN);
                row.putFloat("A", Float.NaN);
                found = true;
            }
        }
        helper.assertTrue(found, "The owner has a saved row");
        mind.load(saved);
        helper.assertTrue(MindRepair.broken(dragon), "The NaN is noticed");

        int fixed = MindRepair.repair(dragon);
        var after = social.remembered(owner);
        helper.assertTrue(fixed >= 3, "At least the three broken values are mended: " + fixed);
        helper.assertTrue(!MindRepair.broken(dragon), "Nothing is left broken");
        helper.assertTrue(after.fear() == 0 && after.anger() == 0 && after.like() == 0, "Broken feelings become neutral: " + after);
        helper.assertTrue(after.ritual() && dragon.isTame() && owner.equals(Dragons.ownerId(dragon)), "It is still tamed by its owner: " + after);
        helper.assertTrue(after.bond() == before.bond() && after.familiarity() == before.familiarity(),
            "Bond and familiarity, which were not broken, are kept: " + before + " -> " + after);
        helper.assertTrue(MindRepair.repair(dragon) == 0, "A mended dragon is not mended again");
        mind.load(saved);
        dragon.tickCount = 0;
        MindRepair.onTick(new EntityTickEvent.Pre(dragon));
        helper.assertTrue(!MindRepair.broken(dragon) && after.equals(social.remembered(owner)),
            "The first tick repairs loaded memories before the AI runs");
        helper.succeed();
    }

    /** NaN can also sit only where a dragon keeps those it has not seen for long, or what it learned about a whole kind. */
    @GameTest(template = "empty")
    public static void nanInLongTermMemoryAloneIsMended(GameTestHelper helper) {
        FaunaCreature dragon = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 2, 2, 2);
        UUID owner = UUID.randomUUID();
        Dragons.adopt(dragon, owner);
        var mind = Dragons.mind(dragon);
        var social = mind.knowledge().social();

        CompoundTag kept = new CompoundTag();
        kept.putUUID("Id", owner);
        kept.putFloat("L", 0.5F);
        kept.putFloat("F", Float.NaN);
        kept.putFloat("A", Float.NaN);
        kept.putFloat("K", 1.0F);
        kept.putFloat("B", 300.0F);
        kept.putBoolean("R", true);
        CompoundTag saved = new CompoundTag();
        mind.save(saved);
        saved.put("Social", new ListTag());
        ListTag rows = new ListTag();
        rows.add(kept);
        saved.put("SocialKept", rows);
        mind.load(saved);
        helper.assertTrue(social.stored(owner) && !social.knows(owner), "The owner is only in long-term memory");
        helper.assertTrue(MindRepair.broken(dragon), "The NaN there is noticed");
        helper.assertTrue(MindRepair.repair(dragon) >= 2 && !MindRepair.broken(dragon), "And mended");
        var after = social.remembered(owner);
        helper.assertTrue(after.fear() == 0 && after.anger() == 0 && after.bond() == 300 && after.like() == 0.5F, "The rest is kept: " + after);

        CompoundTag lesson = new CompoundTag();
        lesson.putString("Kd", "minecraft:player");
        lesson.putFloat("W", 0.2F);
        lesson.putFloat("F", Float.NaN);
        lesson.putFloat("A", Float.NaN);
        ListTag lessons = new ListTag();
        lessons.add(lesson);
        saved = new CompoundTag();
        mind.save(saved);
        saved.put("SocialTaught", lessons);
        mind.load(saved);
        helper.assertTrue(Float.isNaN(social.lean("minecraft:player", null).fear()), "The test needs a broken lesson");
        dragon.tickCount = 1;
        MindRepair.onTick(new EntityTickEvent.Pre(dragon));
        var lean = social.lean("minecraft:player", null);
        helper.assertTrue(Float.isFinite(lean.fear()) && Float.isFinite(lean.anger()) && lean.warmth() > 0, "Mended as the dragon loads: " + lean);
        helper.assertTrue(social.remembered(owner).bond() == 300, "The bond is still kept");
        helper.succeed();
    }

    /**
     * The repair must never touch a healthy dragon. Every species lives a while with its mind running, tamed and untamed; none
     * may be seen as broken, and none may save a single NaN, since the repair zeroes every NaN in a broken dragon's save and must
     * not wipe out a value the engine keeps as NaN on purpose.
     */
    @GameTest(template = "empty", timeoutTicks = 900)
    public static void healthyDragonsOfEverySpeciesAreLeftAlone(GameTestHelper helper) {
        var types = java.util.List.<net.minecraft.world.entity.EntityType<?>>of(ModEntities.NIGHTFURY.get(),
            ModEntities.DEADLYNADDER.get(), ModEntities.SKRILL.get(), ModEntities.MONSTROUSNIGHTMARE.get(), ModEntities.GRONCKLE.get(),
            ModEntities.HIDEOUS_ZIPPLEBACK.get(), ModEntities.WHISPERING_DEATH.get(), ModEntities.TERRIBLE_TERROR.get(),
            ModEntities.HOBGOBBLER.get(), ModEntities.SPEED_STINGER.get(), ModEntities.HOOLIGAN_DRIFTER.get());
        var dragons = new java.util.ArrayList<FaunaCreature>();
        for (int i = 0; i < types.size(); i++) {
            if (!(helper.spawn(types.get(i), 1 + (i % 4) * 2, 2, 1 + (i / 4) * 2) instanceof FaunaCreature dragon)) continue;
            if (i % 2 == 0) Dragons.adopt(dragon, UUID.randomUUID());
            dragons.add(dragon);
        }
        helper.assertTrue(dragons.size() >= 10, "Nearly every species is a dragon: " + dragons.size());
        helper.runAfterDelay(600, () -> {
            for (FaunaCreature dragon : dragons) {
                String name = dragon.getType().getDescriptionId();
                helper.assertTrue(Dragons.mind(dragon) != null, name + " has a mind");
                helper.assertTrue(!MindRepair.broken(dragon), name + " is not seen as broken");
                CompoundTag saved = new CompoundTag();
                Dragons.mind(dragon).save(saved);
                int nans = MindRepair.clean(saved);
                helper.assertTrue(nans == 0, name + " saves no NaN, so the repair could not wipe out a value kept on purpose: " + nans);
                helper.assertTrue(MindRepair.repair(dragon) == 0, name + " is left alone");
            }
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void cleanReplacesOnlyBrokenNumbers(GameTestHelper helper) {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("ok", 0.5F);
        tag.putFloat("nan", Float.NaN);
        tag.putDouble("inf", Double.POSITIVE_INFINITY);
        CompoundTag inner = new CompoundTag();
        inner.putFloat("deep", Float.NaN);
        inner.putString("name", "kept");
        ListTag list = new ListTag();
        list.add(inner);
        tag.put("list", list);
        helper.assertTrue(MindRepair.clean(tag) == 3, "Three broken numbers are found");
        helper.assertTrue(tag.getFloat("ok") == 0.5F && tag.getFloat("nan") == 0 && tag.getDouble("inf") == 0
            && tag.getList("list", 10).getCompound(0).getFloat("deep") == 0
            && tag.getList("list", 10).getCompound(0).getString("name").equals("kept"), "Only the broken numbers change: " + tag);
        helper.succeed();
    }
}
