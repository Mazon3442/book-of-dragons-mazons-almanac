package local.bodaddon.dragon;

import local.bodaddon.compat.BeyondTheBond;
import local.bodaddon.eel.EelDread;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;

/** How the Almanac's feeders (the Feeding Trough and chest feeding) choose what a dragon eats. */
public final class DragonFood {
    /**
     * How much the dragon wants this food: 0 if it should not be served it, higher is better. A dragon is never served what it
     * will not eat, what Book of Dragons says it dislikes, eels (which it dreads), or, with Beyond the Bond, what it hates. Beyond
     * the Bond's tastes rank first; Book of Dragons' favourite and special foods break ties. Some diets list items that are no
     * meal at all (a Gronckle's gold ore): the engine gets nothing from them, so serving one would waste it and leave the dragon hungry.
     */
    public static int appeal(FaunaCreature dragon, ItemStack stack) {
        if (stack.isEmpty() || !dragon.isFood(stack) || Dragons.isDislikedFood(dragon, stack) || EelDread.isEelItem(stack)
            || !stack.getItem().components().has(DataComponents.FOOD)) return 0;
        int taste = BeyondTheBond.foodTaste(dragon, stack);
        if (taste <= BeyondTheBond.HATES) return 0;
        int own = Dragons.isFavoriteFood(dragon, stack) ? 3 : Dragons.isSpecialFood(dragon, stack) ? 2 : 1;
        return (taste - BeyondTheBond.HATES) * 4 + own;
    }

    /** The stack among these that the dragon wants most, or empty if there is nothing it should be served. */
    public static ItemStack best(FaunaCreature dragon, Iterable<ItemStack> stacks) {
        ItemStack best = ItemStack.EMPTY;
        int bestScore = 0;
        for (ItemStack stack : stacks) {
            int score = appeal(dragon, stack);
            if (score > bestScore) {
                best = stack;
                bestScore = score;
            }
        }
        return best;
    }

    private DragonFood() {}
}
