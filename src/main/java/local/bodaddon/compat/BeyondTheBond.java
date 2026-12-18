package local.bodaddon.compat;

import dev.beyondthebond.Behavior;
import local.bodaddon.Safeguard;
import net.magister.bookofdragons.entity.base.dragon.DragonBase;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/**
 * Optional support for Beyond the Bond, which gives every dragon its own tastes. When it is installed, the Almanac's feeders
 * serve each dragon the food it likes most and never the food it hates. Without it, every food reads as neutral and nothing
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

    /** Kept apart so its Beyond the Bond classes are only loaded once that mod is known to be there. */
    private static final class Tastes {
        static int food(DragonBase dragon, ItemStack food) {
            return Behavior.preference(dragon, "food", Behavior.itemKey(food));
        }
    }

    private BeyondTheBond() {}
}
