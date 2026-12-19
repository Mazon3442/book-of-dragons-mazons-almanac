package local.bodaddon.compat;

import dev.beyondthebond.Behavior;
import dev.beyondthebond.ClimateComfort;
import local.bodaddon.Safeguard;
import net.magister.bookofdragons.entity.base.dragon.DragonBase;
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
    public static int foodTaste(DragonBase dragon, ItemStack food) {
        if (!LOADED) return 0;
        return Safeguard.call(Safeguard.Feature.BEYOND_THE_BOND, () -> Tastes.food(dragon, food), 0);
    }

    /**
     * How a dragon feels about where it is under Beyond the Bond: the climate it is in and the weather now (as Beyond the Bond
     * names them, such as "hot_climate" or "rain"), each with its rating from -2 to 2.
     */
    public record Comfort(String climate, int climateRating, String weather, int weatherRating) {}

    /** The dragon's comfort where it stands, or null when Beyond the Bond is not installed. */
    public static Comfort comfort(DragonBase dragon) {
        if (!LOADED) return null;
        return Safeguard.call(Safeguard.Feature.BEYOND_THE_BOND, () -> Tastes.comfort(dragon), null);
    }

    /** Kept apart so its Beyond the Bond classes are only loaded once that mod is known to be there. */
    private static final class Tastes {
        static int food(DragonBase dragon, ItemStack food) {
            return Behavior.preference(dragon, "food", Behavior.itemKey(food));
        }

        static Comfort comfort(DragonBase dragon) {
            var now = ClimateComfort.conditions(dragon);
            return new Comfort(now.temperature(), now.temperatureRating(), now.weather(), now.weatherRating());
        }
    }

    private BeyondTheBond() {}
}
