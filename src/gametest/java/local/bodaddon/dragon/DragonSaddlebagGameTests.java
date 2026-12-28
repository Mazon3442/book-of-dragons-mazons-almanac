package local.bodaddon.dragon;

import java.util.UUID;
import net.magister.bookofdragons.entity.ModEntities;
import net.magister.bookofdragons.entity.component.InventoryComponent;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.magister.liberanimalium.equip.Equipment;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("bodaddon")
@PrefixGameTestTemplate(false)
public final class DragonSaddlebagGameTests {
    private static final int BAG = InventoryComponent.FIRST_STORAGE;

    private static void giveChest(FaunaCreature dragon) {
        // Since Book of Dragons 1.4.3 a chest hangs from the saddle
        Equipment.of(dragon).wear(new ItemStack(Items.SADDLE));
        Equipment.of(dragon).put(Equipment.of(dragon).fit(new ItemStack(Items.CHEST)), new ItemStack(Items.CHEST));
        if (!Dragons.hasChest(dragon)) throw new IllegalStateException("The test dragon would not wear a chest");
    }

    @GameTest(template = "empty", timeoutTicks = 1500)
    public static void hungryTamedDragonKeepsEatingFromItsChestUntilFull(GameTestHelper helper) {
        FaunaCreature dragon = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 2, 2, 2);
        Dragons.adopt(dragon, UUID.randomUUID());
        giveChest(dragon);
        ItemStack food = java.util.stream.Stream.of(Items.COD, Items.SALMON, Items.BEEF, Items.COOKED_BEEF, Items.COOKED_COD)
            .map(item -> new ItemStack(item, 64)).filter(stack -> DragonFood.appeal(dragon, stack) > 0).findFirst().orElseThrow();
        Dragons.inventory(dragon).setItem(BAG + 0, food.copy());
        Dragons.inventory(dragon).setItem(BAG + 1, new ItemStack(Items.STICK, 5));
        Dragons.needs(dragon).setFoodLevel(5);
        helper.succeedWhen(() -> {
            helper.assertTrue(Dragons.needs(dragon).getFoodLevel() >= 100, "A dragon that ran low must keep eating until it is full");
            helper.assertTrue(Dragons.inventory(dragon).getItem(BAG + 0).getCount() > 0, "It must not empty a big stack to do it");
            helper.assertTrue(Dragons.inventory(dragon).getItem(BAG + 0).getCount() < 64, "It must have eaten from the chest");
            helper.assertTrue(Dragons.inventory(dragon).getItem(BAG + 1).getCount() == 5, "It must leave non-food alone");
        });
    }

    /** Gronckles count gold ore as a special food, but the engine gets no meal from it: it must not block or replace real food. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void gronckleEatsRealFoodInsteadOfGoldOre(GameTestHelper helper) {
        FaunaCreature dragon = helper.spawnWithNoFreeWill(ModEntities.GRONCKLE.get(), 2, 2, 2);
        Dragons.adopt(dragon, UUID.randomUUID());
        giveChest(dragon);
        ItemStack food = java.util.stream.Stream.of(Items.COD, Items.SALMON, Items.BEEF, Items.COOKED_BEEF, Items.COOKED_COD)
            .map(item -> new ItemStack(item, 64)).filter(stack -> DragonFood.appeal(dragon, stack) > 0).findFirst().orElseThrow();
        helper.assertTrue(dragon.isFood(new ItemStack(Items.GOLD_ORE)), "The test needs an item in the diet that is not a meal");
        Dragons.inventory(dragon).setItem(BAG + 1, new ItemStack(Items.GOLD_ORE, 5));
        Dragons.inventory(dragon).setItem(BAG + 2, food.copy());
        Dragons.needs(dragon).setFoodLevel(5);
        helper.succeedWhen(() -> {
            helper.assertTrue(Dragons.needs(dragon).getFoodLevel() > 5, "Gold ore in the chest must not stop the dragon eating");
            helper.assertTrue(Dragons.inventory(dragon).getItem(BAG + 1).getCount() == 5, "Gold ore must be left alone");
        });
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void dragonThatIsNotYetHungryEnoughLeavesTheChestAlone(GameTestHelper helper) {
        FaunaCreature dragon = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 2, 2, 2);
        Dragons.adopt(dragon, UUID.randomUUID());
        giveChest(dragon);
        ItemStack food = java.util.stream.Stream.of(Items.COD, Items.SALMON, Items.BEEF, Items.COOKED_BEEF, Items.COOKED_COD)
            .map(item -> new ItemStack(item, 3)).filter(stack -> DragonFood.appeal(dragon, stack) > 0).findFirst().orElseThrow();
        Dragons.inventory(dragon).setItem(BAG + 0, food.copy());
        Dragons.needs(dragon).setFoodLevel(90);
        helper.runAfterDelay(80, () -> {
            helper.assertTrue(Dragons.inventory(dragon).getItem(BAG + 0).getCount() == 3, "A dragon above the hunger level must not eat");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void dragonsWithoutAChestOrHungerDoNotEat(GameTestHelper helper) {
        FaunaCreature hungryNoChest = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 2, 2, 2);
        Dragons.adopt(hungryNoChest, UUID.randomUUID());
        Dragons.needs(hungryNoChest).setFoodLevel(10);
        Dragons.inventory(hungryNoChest).setItem(BAG + 0, new ItemStack(Items.COD, 3));
        FaunaCreature full = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 4, 2, 2);
        Dragons.adopt(full, UUID.randomUUID());
        giveChest(full);
        Dragons.needs(full).setFoodLevel(100);
        Dragons.inventory(full).setItem(BAG + 0, new ItemStack(Items.COD, 3));
        helper.runAfterDelay(90, () -> {
            helper.assertTrue(Dragons.inventory(hungryNoChest).getItem(BAG + 0).getCount() == 3, "No chest, no feeding");
            helper.assertTrue(Dragons.inventory(full).getItem(BAG + 0).getCount() == 3, "A full dragon must not eat");
            helper.succeed();
        });
    }
}
