package local.bodaddon.dragon;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import net.magister.bookofdragons.entity.base.dragon.DragonModule;
import net.magister.bookofdragons.entity.base.dragon.DragonParts;
import net.magister.liberanimalium.body.appearance.Appearance;
import net.magister.liberanimalium.body.keeping.KeepingPart;
import net.magister.liberanimalium.body.locomotion.Motion;
import net.magister.liberanimalium.body.mind.MindPart;
import net.magister.liberanimalium.body.needs.NeedsPart;
import net.magister.liberanimalium.body.stats.Stats;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.magister.liberanimalium.chassis.component.IncapacitationComponent;
import net.magister.liberanimalium.chassis.component.simulation.FaunaNeedsSystem;
import net.magister.liberanimalium.core.Fauna;
import net.magister.liberanimalium.core.SpeciesKey;
import net.magister.liberanimalium.core.StateStore;
import net.magister.liberanimalium.fauna.api.AnimalHandle;
import net.magister.liberanimalium.fauna.api.Order;
import net.magister.liberanimalium.fauna.core.FaunaMind;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

/**
 * Everything the Almanac asks of a dragon, in one place. Since Book of Dragons 1.4.3 there is no dragon class: a dragon is a
 * FAUNA Engine creature that carries Book of Dragons' dragon module, and its mind, needs, owner and looks are separate parts of
 * its body. Yaks and Book of Dragons' own eels are the same kind of creature, so always recognise a dragon with {@link #of}.
 */
public final class Dragons {
    /**
     * This entity as a dragon, or null if it is not one. Also null if an update took away what tells a dragon apart: this is asked
     * for every entity before any {@link local.bodaddon.Safeguard} is entered, so it must never throw.
     */
    public static FaunaCreature of(Entity entity) {
        try {
            return entity instanceof FaunaCreature creature && DragonModule.is(creature) ? creature : null;
        } catch (LinkageError e) {
            return null;
        }
    }

    public static List<FaunaCreature> in(Level level, AABB box) {
        return in(level, box, dragon -> true);
    }

    public static List<FaunaCreature> in(Level level, AABB box, Predicate<? super FaunaCreature> wanted) {
        return level.getEntitiesOfClass(FaunaCreature.class, box, creature -> of(creature) != null && wanted.test(creature));
    }

    // --- species and looks --------------------------------------------------------------------

    public static SpeciesKey species(FaunaCreature dragon) { return Fauna.speciesOf(dragon); }

    /** The species' plain name, such as "nightfury": what the Almanac has always saved and sent. */
    public static String speciesId(FaunaCreature dragon) { return species(dragon).name(); }

    public static Appearance looks(FaunaCreature dragon) { return Appearance.of(dragon); }

    /** Recomputes the dragon's stats and applies them to it. */
    public static void refreshStats(FaunaCreature dragon) { Stats.of(dragon).recalculate(); }

    // --- mind and owner -----------------------------------------------------------------------

    /** The dragon as its own mind sees it. */
    public static AnimalHandle handle(FaunaCreature dragon) { return MindPart.handleOf(dragon); }

    /** The dragon's mind, or null where it has none, as on the client. */
    public static FaunaMind mind(FaunaCreature dragon) {
        MindPart part = MindPart.of(dragon);
        return part == null ? null : part.mind();
    }

    public static boolean asleep(FaunaCreature dragon) { return handle(dragon).asleep(); }

    public static float hungerLevel(FaunaCreature dragon) { return handle(dragon).hungerLevel(); }

    public static UUID ownerId(FaunaCreature dragon) { return KeepingPart.of(dragon).ownerId(); }

    public static Order order(FaunaCreature dragon) { return KeepingPart.of(dragon).order(); }

    public static void adopt(FaunaCreature dragon, UUID owner) { KeepingPart.of(dragon).adopt(owner); }

    /** The dragon's bond with someone, from 0 to 1000. */
    public static int bond(FaunaCreature dragon, UUID who) { return KeepingPart.of(dragon).bond(who); }

    /** Raises the bond. The engine never lowers one this way. */
    public static void setBond(FaunaCreature dragon, UUID who, int bond) { KeepingPart.of(dragon).setBond(who, bond); }

    // --- needs, food and injuries -------------------------------------------------------------

    public static FaunaNeedsSystem needs(FaunaCreature dragon) { return NeedsPart.of(dragon).hungerSystem(); }

    public static boolean isEating(FaunaCreature dragon) { return NeedsPart.of(dragon).isEating(); }

    public static void startEating(FaunaCreature dragon, ItemEntity food) { NeedsPart.of(dragon).startEating(food); }

    public static IncapacitationComponent injuries(FaunaCreature dragon) { return NeedsPart.of(dragon).injurySystem(); }

    public static boolean incapacitated(FaunaCreature dragon) { return NeedsPart.of(dragon).incapacitated(); }

    /** What Book of Dragons keeps about this one dragon, such as a wound that grounds it. */
    public static StateStore state(FaunaCreature dragon) { return dragon.faunaBody().store(); }

    public static boolean groundedByWound(FaunaCreature dragon) { return DragonParts.of(dragon).life().isGroundedByWound(); }

    public static boolean isFavoriteFood(FaunaCreature dragon, ItemStack stack) {
        return lists(looks(dragon).gameplay().favoriteFoods(), stack);
    }

    public static boolean isSpecialFood(FaunaCreature dragon, ItemStack stack) {
        return lists(looks(dragon).gameplay().specialFoods(), stack);
    }

    public static boolean isDislikedFood(FaunaCreature dragon, ItemStack stack) {
        return lists(looks(dragon).gameplay().dislikedFoods(), stack);
    }

    private static boolean lists(Set<ResourceLocation> foods, ItemStack stack) {
        return foods.contains(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    // --- body ---------------------------------------------------------------------------------

    public static boolean isFlying(FaunaCreature dragon) { return Motion.of(dragon).flying(); }

    /** Whether the dragon wears a chest. */
    public static boolean hasChest(FaunaCreature dragon) { return DragonParts.of(dragon).life().hasStorage(); }

    public static SimpleContainer inventory(FaunaCreature dragon) { return DragonParts.of(dragon).life().getInventory(); }

    private Dragons() {}
}
