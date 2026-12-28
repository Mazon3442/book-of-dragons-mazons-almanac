package local.bodaddon.dragon;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import local.bodaddon.BodAddon;
import local.bodaddon.Safeguard;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.magister.liberanimalium.fauna.arbiter.Arbiter;
import net.magister.liberanimalium.fauna.core.FaunaMind;
import net.magister.liberanimalium.fauna.know.Obedience;
import net.magister.liberanimalium.fauna.know.Representation;
import net.magister.liberanimalium.fauna.know.SocialBook;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Mends dragons whose mind holds NaN, which the Stable Plate could cause before 0.6.3. NaN spreads, is saved with the
 * dragon and stops it sleeping. Every NaN in its save becomes 0 and is loaded back through the engine, so taming and
 * bond are kept.
 */
public final class MindRepair {
    private static final int CHECK_PERIOD = 600;

    /** The engine's running drive scores. One that went NaN never recovers, as every update mixes the old value in. */
    private static final Field SMOOTHED = field(Arbiter.class, "smoothed");
    // FAUNA saves the post and last sighting, but not the live compliance read by its social AI.
    private static final Field VALUE = field(Obedience.class, "value");

    private static Field field(Class<?> type, String name) {
        try {
            Field field = type.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private static float[] smoothed(FaunaMind mind) {
        if (SMOOTHED == null) throw new IllegalStateException("FAUNA Engine no longer has Arbiter.smoothed");
        try {
            return (float[]) SMOOTHED.get(mind.arbiter());
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    @SubscribeEvent
    public static void onTick(EntityTickEvent.Pre event) {
        if (!(Dragons.of(event.getEntity()) instanceof FaunaCreature dragon) || !(dragon.level() instanceof ServerLevel)) return;
        Safeguard.run(Safeguard.Feature.MIND_REPAIR, () -> {
            // Check loaded memories before the first AI update. Between full scans guard the live input every tick.
            FaunaMind mind = Dragons.mind(dragon);
            if (mind == null || (dragon.tickCount > 1 && (dragon.tickCount + dragon.getId()) % CHECK_PERIOD != 0
                && Float.isFinite(mind.knowledge().obedience().compliance()))) return;
            int fixed = repair(dragon, dragon.tickCount <= 1);
            if (fixed > 0) BodAddon.LOGGER.info("Mazon's Almanac mended {} broken values in the mind of {} ({})", fixed,
                dragon.getName().getString(), dragon.getUUID());
        });
    }

    /** Cheap: does not save the mind. Values only readable from the save are covered when a dragon is loaded. */
    public static boolean broken(FaunaCreature dragon) {
        FaunaMind mind = Dragons.mind(dragon);
        if (mind == null) return false;
        if (!Float.isFinite(mind.knowledge().obedience().compliance())) return true;
        for (float score : smoothed(mind)) {
            if (!Float.isFinite(score)) return true;
        }
        SocialBook social = mind.knowledge().social();
        for (UUID id : social.acquaintances()) {
            if (bad(social.of(id)) || bad(social.remembered(id))) return true;
        }
        for (Representation rep : mind.knowledge().all()) {
            if (bad(rep)) return true;
        }
        return false;
    }

    /** Mends the dragon if it is broken. Returns how many values were mended (live impressions count one each). */
    public static int repair(FaunaCreature dragon) {
        return repair(dragon, false);
    }

    /** With {@code readSave}, looks through everything the mind saves even if nothing seems broken. */
    static int repair(FaunaCreature dragon, boolean readSave) {
        FaunaMind mind = Dragons.mind(dragon);
        if (mind == null || !readSave && !broken(dragon)) return 0;
        CompoundTag saved = new CompoundTag();
        mind.save(saved);
        int fixed = clean(saved);
        if (fixed > 0) mind.load(saved);
        Obedience obedience = mind.knowledge().obedience();
        if (!Float.isFinite(obedience.compliance())) {
            // Restore the engine's initial value until its next integration. forceComply would also lock it there.
            if (VALUE == null) throw new IllegalStateException("FAUNA Engine no longer has Obedience.value");
            try {
                VALUE.setFloat(obedience, 0.0F);
                fixed++;
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
        float[] scores = smoothed(mind);
        for (int i = 0; i < scores.length; i++) {
            if (!Float.isFinite(scores[i])) {
                scores[i] = 0;
                fixed++;
            }
        }
        List<UUID> stale = new ArrayList<>();
        for (Representation rep : mind.knowledge().all()) {
            if (bad(rep)) stale.add(rep.id());
        }
        // Forgotten only as a live impression: the cleaned opinion stays, and the dragon meets them again at its next look round.
        stale.forEach(id -> mind.forget(id, true));
        return fixed + stale.size();
    }

    /** Replaces every NaN or infinite number in the tag with 0. Returns how many were replaced. */
    static int clean(Tag tag) {
        int fixed = 0;
        if (tag instanceof CompoundTag compound) {
            for (String key : List.copyOf(compound.getAllKeys())) {
                Tag child = compound.get(key);
                if (badNumber(child)) {
                    compound.put(key, child instanceof FloatTag ? FloatTag.valueOf(0) : DoubleTag.valueOf(0));
                    fixed++;
                } else {
                    fixed += clean(child);
                }
            }
        } else if (tag instanceof ListTag list) {
            for (int i = 0; i < list.size(); i++) {
                Tag child = list.get(i);
                if (badNumber(child)) {
                    list.set(i, child instanceof FloatTag ? FloatTag.valueOf(0) : DoubleTag.valueOf(0));
                    fixed++;
                } else {
                    fixed += clean(child);
                }
            }
        }
        return fixed;
    }

    private static boolean badNumber(Tag tag) {
        return tag instanceof FloatTag f && !Float.isFinite(f.getAsFloat()) || tag instanceof DoubleTag d && !Double.isFinite(d.getAsDouble());
    }

    private static boolean bad(SocialBook.Opinion o) {
        return !Float.isFinite(o.like()) || !Float.isFinite(o.fear()) || !Float.isFinite(o.anger()) || !Float.isFinite(o.familiarity())
            || !Float.isFinite(o.bond());
    }

    private static boolean bad(Representation rep) {
        return rep.relation() != null && !Float.isFinite(rep.relation().intensity()) || !Float.isFinite(rep.fear()) || !Float.isFinite(rep.anger())
            || !Float.isFinite(rep.heat()) || !Float.isFinite(rep.alarm()) || !Float.isFinite(rep.word()) || !Float.isFinite(rep.manner())
            || !Float.isFinite(rep.crowding());
    }

    private MindRepair() {}
}
