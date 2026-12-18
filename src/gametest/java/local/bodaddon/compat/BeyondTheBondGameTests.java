package local.bodaddon.compat;

import java.util.ArrayList;
import java.util.List;

import dev.beyondthebond.DragonProfile;
import local.bodaddon.dragon.DragonFood;
import net.magister.bookofdragons.entity.ModEntities;
import net.magister.bookofdragons.entity.base.dragon.DragonBase;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Run with -PwithBeyondTheBond to test against Beyond the Bond; without it these check the feeders still work alone. */
@GameTestHolder("bodaddon")
@PrefixGameTestTemplate(false)
public final class BeyondTheBondGameTests {
    /** The trough and chest feeding serve a dragon the food it loves first, and never the food it hates. */
    @GameTest(template = "empty")
    public static void feedersFollowADragonsTastes(GameTestHelper helper) {
        DragonBase dragon = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 2, 2, 2);
        List<ItemStack> foods = new ArrayList<>();
        for (Item item : BuiltInRegistries.ITEM) {
            ItemStack stack = new ItemStack(item);
            if (DragonFood.appeal(dragon, stack) > 0) foods.add(stack);
            if (foods.size() == 3) break;
        }
        helper.assertTrue(foods.size() == 3, "A Terrible Terror should have at least three foods it will be served");
        ItemStack hated = foods.get(0), neutral = foods.get(1), loved = foods.get(2);

        if (BeyondTheBond.loaded()) {
            setTaste(dragon, hated, -2);
            setTaste(dragon, neutral, 0);
            setTaste(dragon, loved, 2);
            helper.assertTrue(DragonFood.appeal(dragon, hated) == 0, "A hated food is never served");
            helper.assertTrue(DragonFood.best(dragon, List.of(hated, neutral, loved)) == loved, "A loved food comes first");
            helper.assertTrue(DragonFood.best(dragon, List.of(hated)).isEmpty(), "With only hated food, nothing is served");
        } else {
            helper.assertTrue(BeyondTheBond.foodTaste(dragon, loved) == 0, "Without Beyond the Bond every food is neutral");
            helper.assertFalse(DragonFood.best(dragon, foods).isEmpty(), "Without Beyond the Bond the feeders still serve food");
        }
        helper.succeed();
    }

    /** Only called when Beyond the Bond is installed, so its classes are never touched otherwise. */
    private static void setTaste(DragonBase dragon, ItemStack food, int rating) {
        DragonProfile.getOrCreate(dragon).getCompound("preferences").getCompound("food")
            .putInt(BuiltInRegistries.ITEM.getKey(food.getItem()).toString(), rating);
    }
}
