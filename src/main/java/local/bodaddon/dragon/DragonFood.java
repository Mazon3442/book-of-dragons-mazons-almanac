package local.bodaddon.dragon;

import local.bodaddon.compat.BeyondTheBond;
import local.bodaddon.eel.EelDread;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;

public final class DragonFood {
    /**
     * How much the dragon wants this food; 0 means never serve it. Beyond the Bond's tastes rank first, then favourite
     * and special foods. Some diets list items that give no meal (a Gronckle's gold ore): serving one would waste it.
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
