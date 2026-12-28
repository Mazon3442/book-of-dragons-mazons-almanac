package local.bodaddon.compat;

import java.lang.reflect.Method;

import local.bodaddon.Safeguard;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/**
 * Optional support for Beyond the Bond, which gives every dragon its own tastes. When it is installed, the Almanac's feeders
 * serve each dragon the food it likes most and never the food it hates, and the Stable Sign says when a stable dragon dislikes
 * the climate or weather where it stays. Without it, every food reads as neutral, there is no comfort to report, and nothing
 * from it is loaded.
 */
public final class BeyondTheBond {
    public static final String MOD_ID = "beyondthebond";
    /** Beyond the Bond's ratings run from -2 (hates) through 0 (neutral) to 2 (loves). */
    public static final int HATES = -2;

    private static final boolean LOADED = ModList.get().isLoaded(MOD_ID);

    public static boolean loaded() {
        return LOADED;
    }

    /** How much this dragon likes this food under Beyond the Bond, from -2 (hates) to 2 (loves); 0 when it is not installed. */
    public static int foodTaste(FaunaCreature dragon, ItemStack food) {
        if (!LOADED) return 0;
        return Safeguard.call(Safeguard.Feature.BEYOND_THE_BOND, () -> Tastes.food(dragon, food), 0);
    }

    /**
     * How a dragon feels about where it is under Beyond the Bond: the climate it is in and the weather now (as Beyond the Bond
     * names them, such as "hot_climate" or "rain"), each with its rating from -2 to 2.
     */
    public record Comfort(String climate, int climateRating, String weather, int weatherRating) {}

    /** The dragon's comfort where it stands, or null when Beyond the Bond is not installed. */
    public static Comfort comfort(FaunaCreature dragon) {
        if (!LOADED) return null;
        return Safeguard.call(Safeguard.Feature.BEYOND_THE_BOND, () -> Tastes.comfort(dragon), null);
    }

    /**
     * Beyond the Bond's own methods, found by name when first used. Its versions differ in which class they take a dragon as, so
     * the Almanac must not be tied to one. Kept apart so nothing is looked up unless that mod is there.
     */
    private static final class Tastes {
        private static final Method PREFERENCE = method("Behavior", "preference", 3);
        private static final Method ITEM_KEY = method("Behavior", "itemKey", 1);
        private static final Method CONDITIONS = method("ClimateComfort", "conditions", 1);

        static int food(FaunaCreature dragon, ItemStack food) {
            return (int) call(PREFERENCE, null, dragon, "food", call(ITEM_KEY, null, food));
        }

        static Comfort comfort(FaunaCreature dragon) {
            Object now = call(CONDITIONS, null, dragon);
            return new Comfort((String) read(now, "temperature"), (int) read(now, "temperatureRating"),
                (String) read(now, "weather"), (int) read(now, "weatherRating"));
        }

        private static Method method(String owner, String name, int parameters) {
            try {
                for (Method m : Class.forName("dev.beyondthebond." + owner).getMethods())
                    if (m.getName().equals(name) && m.getParameterCount() == parameters) return m;
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException(e);
            }
            throw new IllegalStateException("Beyond the Bond has no " + owner + "." + name);
        }

        private static Object read(Object from, String name) {
            try {
                return call(from.getClass().getMethod(name), from);
            } catch (NoSuchMethodException e) {
                throw new IllegalStateException(e);
            }
        }

        private static Object call(Method method, Object on, Object... args) {
            try {
                return method.invoke(on, args);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private BeyondTheBond() {}
}
