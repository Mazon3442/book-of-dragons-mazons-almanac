package local.bodaddon;

import local.bodaddon.dragon.Dragons;
import local.bodaddon.editor.GeneEdits;
import net.magister.bookofdragons.entity.ModEntities;
import net.magister.bookofdragons.entity.data.DragonType;
import net.magister.liberanimalium.body.stats.PrimaryAttribute;
import net.magister.liberanimalium.body.stats.Stats;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MobSpawnType;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("bodaddon")
@PrefixGameTestTemplate(false)
public final class RatingsGameTests {
    /** All in one tick, so the changed setting never reaches another test's dragons. */
    @GameTest(template = "empty")
    public static void aRatingMovesTheRealStatAndReloadingKeepsHealth(GameTestHelper helper) {
        ModConfigSpec.EnumValue<BodAddonConfig.Rating> con = BodAddonConfig.SPEC.getValues().get("ratings.terrible_terror.CON");
        FaunaCreature dragon = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 2, 2, 2);
        dragon.finalizeSpawn(helper.getLevel(), helper.getLevel().getCurrentDifficultyAt(dragon.blockPosition()), MobSpawnType.NATURAL, null);   // rolls its genes
        float usual = dragon.getMaxHealth();
        try {
            float low = rated(helper, dragon, con, BodAddonConfig.Rating.D);
            float high = rated(helper, dragon, con, BodAddonConfig.Rating.S);
            checkHealthSteps(helper, dragon);
            helper.assertTrue(low < usual && usual < high, "D must lower health and S raise it: " + low + " < " + usual + " < " + high);
        } finally {
            con.set(BodAddonConfig.Rating.DEFAULT);
        }
        Dragons.refreshStats(dragon);
        checkHealthSteps(helper, dragon);
        helper.assertTrue(Math.abs(dragon.getMaxHealth() - usual) < 0.01F, "DEFAULT must give back the usual health");
        helper.succeed();
    }

    /** The health the editor offers must be the health the dragon then gets. Puts the dragon's own step back. */
    private static void checkHealthSteps(GameTestHelper helper, FaunaCreature dragon) {
        var steps = GeneEdits.healthSteps(dragon);
        helper.assertTrue(steps.health().length > 0, "The editor must offer health steps");
        for (int i = 0; i < steps.health().length; i++) {
            GeneEdits.setHealthStep(dragon, i);
            helper.assertTrue(Math.abs(dragon.getMaxHealth() - steps.health()[i]) < 0.01F,
                "Health step " + i + " promised " + steps.health()[i] + " but gave " + dragon.getMaxHealth());
        }
        GeneEdits.setHealthStep(dragon, steps.current());
    }

    /** Every species has its own stat curves. */
    @GameTest(template = "empty")
    public static void theEditorPromisesTheRightHealthForEverySpecies(GameTestHelper helper) {
        for (DragonType type : DragonType.present()) {
            var entity = type.getEntityType().create(helper.getLevel());
            if (!(Dragons.of(entity) instanceof FaunaCreature dragon)) {
                helper.fail(type + " is not a dragon");
                return;
            }
            dragon.setPos(helper.absoluteVec(new net.minecraft.world.phys.Vec3(2, 2, 2)));
            dragon.finalizeSpawn(helper.getLevel(), helper.getLevel().getCurrentDifficultyAt(dragon.blockPosition()), MobSpawnType.NATURAL, null);
            checkHealthSteps(helper, dragon);
        }
        helper.succeed();
    }

    private static String genes(FaunaCreature dragon) {
        return java.util.Arrays.stream(PrimaryAttribute.values()).map(a -> a + "=" + Stats.of(dragon).attribute(a)).toList().toString();
    }

    private static float rated(GameTestHelper helper, FaunaCreature dragon, ModConfigSpec.EnumValue<BodAddonConfig.Rating> stat,
            BodAddonConfig.Rating rating) {
        stat.set(rating);
        Dragons.refreshStats(dragon);
        float max = dragon.getMaxHealth();
        for (float part : new float[] {1.0F, 0.5F}) {
            dragon.setHealth(max * part);
            FaunaCreature current = dragon;
            for (int i = 0; i < 3; i++) {   // more than once: a small loss each time a chunk loads would add up
                CompoundTag saved = current.saveWithoutId(new CompoundTag());
                if (current != dragon) current.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                current = ModEntities.TERRIBLE_TERROR.get().create(helper.getLevel());
                current.load(saved);
                current.setUUID(java.util.UUID.randomUUID());
                helper.assertTrue(helper.getLevel().addFreshEntity(current), "The reloaded dragon must join the world");
            }
            helper.assertTrue(Math.abs(current.getMaxHealth() - max) < 0.01F && Math.abs(current.getHealth() - max * part) < 0.01F,
                rating + ": reloading changed health from " + max * part + "/" + max + " to " + current.getHealth() + "/" + current.getMaxHealth()
                    + ", genes " + genes(dragon) + " to " + genes(current));
            current.discard();
        }
        return max;
    }
}
