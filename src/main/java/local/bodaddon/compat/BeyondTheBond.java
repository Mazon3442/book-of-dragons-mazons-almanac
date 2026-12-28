package local.bodaddon.compat;

import java.lang.reflect.Method;

import local.bodaddon.Safeguard;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/** Optional support for Beyond the Bond. Without it every food reads as neutral and nothing from it is loaded. */
public final class BeyondTheBond {
    public static final String MOD_ID = "beyondthebond";
    /** Beyond the Bond's ratings run from -2 (hates) through 0 (neutral) to 2 (loves). */
    public static final int HATES = -2;

    private static final boolean LOADED = ModList.get().isLoaded(MOD_ID);

    public static boolean loaded() {
        return LOADED;
    }

    /** From -2 (hates) to 2 (loves); 0 without Beyond the Bond. */
    public static int foodTaste(FaunaCreature dragon, ItemStack food) {
        if (!LOADED) return 0;
        return Safeguard.call(Safeguard.Feature.BEYOND_THE_BOND, () -> Tastes.food(dragon, food), 0);
    }

    /** Climate and weather by Beyond the Bond's own names, such as "hot_climate", each rated -2 to 2. */
    public record Comfort(String climate, int climateRating, String weather, int weatherRating) {}

    /** The dragon's comfort where it stands, or null when Beyond the Bond is not installed. */
    public static Comfort comfort(FaunaCreature dragon) {
        if (!LOADED) return null;
        return Safeguard.call(Safeguard.Feature.BEYOND_THE_BOND, () -> Tastes.comfort(dragon), null);
    }

    /** Found by name because Beyond the Bond's versions differ in which class they take a dragon as. */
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
