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
        dragon.finalizeSpawn(helper.getLevel(), helper.getLevel().getCurrentDifficultyAt(dragon.blockPosition()), MobSpawnType.NATURAL, null);
        // A dragon born with the lowest or highest health could not move further.
        GeneEdits.setHealthStep(dragon, GeneEdits.healthSteps(dragon).health().length / 2);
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

    /** A dragon saved in the middle of dying must stay dead when its area loads, whatever the ratings. */
    @GameTest(template = "empty")
    public static void aRatingNeverRevivesADyingDragonAsItLoads(GameTestHelper helper) {
        ModConfigSpec.EnumValue<BodAddonConfig.Rating> con = BodAddonConfig.SPEC.getValues().get("ratings.terrible_terror.CON");
        FaunaCreature dragon = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 2, 2, 2);
        dragon.finalizeSpawn(helper.getLevel(), helper.getLevel().getCurrentDifficultyAt(dragon.blockPosition()), MobSpawnType.NATURAL, null);
        dragon.setHealth(0);
        CompoundTag saved = dragon.saveWithoutId(new CompoundTag());
        dragon.discard();
        for (BodAddonConfig.Rating rating : new BodAddonConfig.Rating[] {BodAddonConfig.Rating.DEFAULT, BodAddonConfig.Rating.S, BodAddonConfig.Rating.D}) {
            con.set(rating);
            try {
                FaunaCreature loaded = ModEntities.TERRIBLE_TERROR.get().create(helper.getLevel());
                loaded.load(saved);
                loaded.setUUID(java.util.UUID.randomUUID());
                helper.assertTrue(helper.getLevel().addFreshEntity(loaded), "The dying dragon must load");
                float health = loaded.getHealth();
                loaded.discard();
                helper.assertTrue(health <= 0, rating + " brought a dying dragon back with " + health + " health");
            } finally {
                con.set(BodAddonConfig.Rating.DEFAULT);
            }
        }
        helper.succeed();
    }

    /** Riders fly dragons with the ratings the server sends, so every one that is set must arrive, and nothing else. */
    @GameTest(template = "empty")
    public static void theServerTellsPlayersItsRatings(GameTestHelper helper) {
        ModConfigSpec.EnumValue<BodAddonConfig.Rating> agi = BodAddonConfig.SPEC.getValues().get("ratings.nightfury.AGI");
        ModConfigSpec.EnumValue<BodAddonConfig.Rating> con = BodAddonConfig.SPEC.getValues().get("ratings.skrill.CON");
        helper.assertTrue(BodAddonConfig.ratings().shifts().isEmpty(), "Nothing to tell while every rating is on DEFAULT");
        try {
            agi.set(BodAddonConfig.Rating.S);
            con.set(BodAddonConfig.Rating.D);
            var buffer = new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), helper.getLevel().registryAccess());
            BodAddonConfig.Ratings.CODEC.encode(buffer, BodAddonConfig.ratings());
            var got = BodAddonConfig.Ratings.CODEC.decode(buffer).shifts();
            helper.assertTrue(got.equals(java.util.Map.of("nightfury.AGI", 37, "skrill.CON", -35)), "The ratings must arrive unchanged: " + got);
        } finally {
            agi.set(BodAddonConfig.Rating.DEFAULT);
            con.set(BodAddonConfig.Rating.DEFAULT);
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
