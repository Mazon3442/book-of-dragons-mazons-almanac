package local.bodaddon.smoke;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

import local.bodaddon.BodAddon;
import local.bodaddon.ModBlocks;
import local.bodaddon.ModItems;
import local.bodaddon.editor.DragonEdits;
import local.bodaddon.editor.EditAction;
import local.bodaddon.editor.EditorPayloads;
import local.bodaddon.editor.GeneEdits;
import local.bodaddon.editor.VariantEdits;
import local.bodaddon.stable.PlateData;
import local.bodaddon.trough.FeedingTroughBlock;
import local.bodaddon.trough.FeedingTroughBlockEntity;
import net.magister.bookofdragons.entity.ModEntities;
import local.bodaddon.dragon.Dragons;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.magister.liberanimalium.chassis.component.command.Stance;
import net.magister.liberanimalium.roost.RoostBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Test only. The first half of the removal check ({@code gradlew removalTest}): with Mazon's Almanac installed, builds a world
 * where dragons have been through every Almanac feature that writes to a dragon, records each dragon's saved data in
 * removal-manifest.txt, saves and quits. The second half (the bodaddonprobe mod in src/removal) then opens the world without
 * the Almanac and checks every dragon is still there and what changed.
 */
@EventBusSubscriber(modid = BodAddon.MOD_ID, value = Dist.CLIENT)
public final class RemovalWorldMaker {
    static final boolean ENABLED = "make".equals(System.getProperty("bodaddon.removal"));
    static final String WORLD = "bodaddon-removal";

    private static boolean worldStarted;
    private static int tick = -1;
    private static boolean finished;
    private static BlockPos origin;
    private static final Map<String, UUID> dragons = new LinkedHashMap<>();
    private static final List<String> notes = new ArrayList<>();

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        if (!ENABLED || finished) return;
        Minecraft mc = Minecraft.getInstance();
        try {
            if (!worldStarted && mc.level == null && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
                worldStarted = true;
                startWorld(mc);
            } else if (mc.level != null && mc.player != null && mc.getSingleplayerServer() != null) {
                mc.getToasts().clear();
                switch (++tick) {
                    case 40 -> onServer(mc, RemovalWorldMaker::buildScene);
                    // Let the dragons live a little: the plate takes hold, effects tick, minds remember.
                    case 300 -> onServer(mc, RemovalWorldMaker::writeManifestAndSave);
                    case 360 -> finish(mc);
                    default -> { }
                }
            }
        } catch (Throwable t) {
            notes.add("maker threw " + t);
            BodAddon.LOGGER.error("Removal world maker failed", t);
            finish(mc);
        }
    }

    private static void startWorld(Minecraft mc) throws IOException {
        Path saves = FMLPaths.GAMEDIR.get().resolve("saves").resolve(WORLD);
        if (Files.exists(saves)) {
            try (Stream<Path> walk = Files.walk(saves)) {
                for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
        Files.deleteIfExists(FMLPaths.GAMEDIR.get().resolve("removal-manifest.txt"));
        Files.deleteIfExists(FMLPaths.GAMEDIR.get().resolve("removal-result.txt"));
        GameRules rules = new GameRules();
        rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
        LevelSettings settings = new LevelSettings(WORLD, GameType.CREATIVE, false, Difficulty.PEACEFUL, true, rules,
            WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(WORLD, settings, new WorldOptions(1234L, false, false),
            access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
            mc.screen);
    }

    private interface ServerStep {
        void run(ServerLevel level, ServerPlayer player) throws Exception;
    }

    private static void onServer(Minecraft mc, ServerStep step) {
        var server = mc.getSingleplayerServer();
        UUID me = mc.player.getUUID();
        server.execute(() -> {
            try {
                ServerPlayer player = server.getPlayerList().getPlayer(me);
                step.run(player.serverLevel(), player);
            } catch (Throwable t) {
                notes.add("server step threw " + t);
                BodAddon.LOGGER.error("Removal world maker server step failed", t);
            }
        });
    }

    /** One dragon per Almanac feature that writes to a dragon, plus untouched ones to compare against. */
    private static void buildScene(ServerLevel level, ServerPlayer player) {
        origin = player.blockPosition();
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        int[] x = {-12};
        BiConsumer<String, Feature> make = (label, feature) -> make(level, player, label, ModEntities.TERRIBLE_TERROR.get(), x, feature);

        make.accept("control-tamed", d -> Dragons.adopt(d, player.getUUID()));
        make(level, player, "control-wild", ModEntities.TERRIBLE_TERROR.get(), x, d -> { });
        make.accept("sketchbook-variants", d -> {
            Dragons.adopt(d, player.getUUID());
            int rows = VariantEdits.rows(d).length;
            if (rows == 0) notes.add("sketchbook-variants: no variant rows to edit");
            for (int row = 0; row < rows; row++) VariantEdits.set(d, row, 1);
        });
        make.accept("editor-health-gene", d -> {
            Dragons.adopt(d, player.getUUID());
            var steps = GeneEdits.healthSteps(d);
            if (steps.health().length == 0) notes.add("editor-health-gene: no health steps");
            GeneEdits.setHealthStep(d, Math.max(0, steps.health().length - 1));
        });
        make.accept("editor-traits-bond", d -> {
            act(player, d, EditAction.TAME, 0, 0);
            act(player, d, EditAction.SET_BOND, 0, 1000);
            act(player, d, EditAction.SET_TRAIT, 0, 0.9F);
            act(player, d, EditAction.SET_TRAIT, 2, 0.1F);
            act(player, d, EditAction.SET_MAX_HEALTH, 0, d.getMaxHealth());
        });
        make.accept("editor-variant", d -> {
            act(player, d, EditAction.TAME, 0, 0);
            act(player, d, EditAction.SET_VARIANT, 1, 0);
        });
        make(level, player, "nip-wild", ModEntities.TERRIBLE_TERROR.get(), x, d -> use(player, d, new ItemStack(ModItems.DRAGON_NIP.get())));
        make.accept("nip-tamed", d -> {
            Dragons.adopt(d, player.getUUID());
            use(player, d, new ItemStack(ModItems.DRAGON_NIP.get()));
        });
        make.accept("sagefruit", d -> {
            Dragons.adopt(d, player.getUUID());
            use(player, d, new ItemStack(ModItems.SAGEFRUIT.get()));
        });
        make.accept("treat", d -> {
            Dragons.adopt(d, player.getUUID());
            use(player, d, new ItemStack(ModItems.DRAGON_TREAT.get()));
        });
        make.accept("poultice", d -> {
            Dragons.adopt(d, player.getUUID());
            d.getPersistentData().putInt("bodaddon_poultice_ticks", 1000);
        });
        make.accept("grudge", d -> {
            Dragons.adopt(d, player.getUUID());
            var social = Dragons.mind(d).knowledge().social();
            social.angerTo(player.getUUID(), 0.7F, social.remembered(player.getUUID()).ritual());
        });
        make(level, player, "chest-almanac-items", ModEntities.GRONCKLE.get(), x, d -> {
            Dragons.adopt(d, player.getUUID());
            var worn = net.magister.liberanimalium.equip.Equipment.of(d);
            worn.wear(new ItemStack(net.minecraft.world.item.Items.SADDLE));
            ItemStack chest = new ItemStack(net.minecraft.world.item.Items.CHEST);
            worn.put(worn.fit(chest), chest);
            var inventory = Dragons.inventory(d);   // the chest's own slots start at 2
            if (inventory == null || inventory.getContainerSize() < 5) {
                notes.add("chest-almanac-items: no chest inventory");
                return;
            }
            inventory.setItem(2, new ItemStack(ModItems.DRAGON_TREAT.get(), 5));
            inventory.setItem(3, new ItemStack(ModItems.COOKED_EEL.get(), 3));
            inventory.setItem(4, new ItemStack(ModItems.SKETCHBOOK_PAGE.get()));
        });
        make(level, player, "nightmare-edited", ModEntities.MONSTROUSNIGHTMARE.get(), x, d -> {
            act(player, d, EditAction.TAME, 0, 0);
            for (int row = 0; row < VariantEdits.rows(d).length; row++) VariantEdits.set(d, row, 1);
            GeneEdits.setHealthStep(d, 0);
        });
        buildStable(level, player);
    }

    /** A roost with a Stable Sign and a linked trough, and a dragon assigned to it under a stay order, held by the plate. */
    private static void buildStable(ServerLevel level, ServerPlayer player) {
        BlockPos roost = origin.offset(0, 0, 12);
        BlockPos sign = roost.offset(3, 0, 0);
        level.setBlock(roost, BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("bookofdragons", "roost_controller"))
            .defaultBlockState(), 3);
        level.setBlock(sign, ModBlocks.STABLE_SIGN.get().defaultBlockState(), 3);
        PlateData.get(level).put(sign, roost);
        BlockPos foot = roost.offset(-3, 0, 0);
        var trough = ModBlocks.FEEDING_TROUGH.get().defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.NORTH);
        level.setBlock(foot, trough, 3);
        level.setBlock(foot.relative(Direction.NORTH.getClockWise()), trough.setValue(FeedingTroughBlock.PART, BedPart.HEAD), 3);
        if (level.getBlockEntity(foot) instanceof FeedingTroughBlockEntity t) {
            t.linkStable(roost);
            t.setItem(0, new ItemStack(net.minecraft.world.item.Items.COOKED_COD, 16));
        }
        FaunaCreature dragon = spawn(level, ModEntities.TERRIBLE_TERROR.get(), roost.offset(1, 0, 2));
        Dragons.adopt(dragon, player.getUUID());
        Dragons.needs(dragon).setFoodLevel(100);
        net.magister.liberanimalium.body.keeping.Orders.of(dragon).setCommandForced(Stance.STAY, Stance.STAY.defaultModifier());
        var roostEntity = (RoostBlockEntity) level.getBlockEntity(roost);
        roostEntity.setPlacedBy(player.getUUID());
        String refusal = roostEntity.assign(dragon);
        if (refusal != null) notes.add("stable-held: not assigned: " + refusal);
        dragons.put("stable-held", dragon.getUUID());
    }

    private interface Feature {
        void apply(FaunaCreature dragon) throws Exception;
    }

    private static void make(ServerLevel level, ServerPlayer player, String label, EntityType<? extends FaunaCreature> type, int[] x, Feature feature) {
        FaunaCreature dragon = spawn(level, type, origin.offset(x[0], 0, 5));
        x[0] += 3;
        try {
            feature.apply(dragon);
        } catch (Exception | LinkageError e) {
            notes.add(label + ": setting up threw " + e);
        }
        dragons.put(label, dragon.getUUID());
    }

    private static FaunaCreature spawn(ServerLevel level, EntityType<? extends FaunaCreature> type, BlockPos at) {
        FaunaCreature dragon = type.create(level);
        dragon.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        dragon.finalizeSpawn(level, level.getCurrentDifficultyAt(at), MobSpawnType.COMMAND, null);
        level.addFreshEntity(dragon);
        return dragon;
    }

    private static void act(ServerPlayer player, FaunaCreature dragon, EditAction action, int index, float value) {
        DragonEdits.handle(player, new EditorPayloads.Act(dragon.getId(), action, index, value));
    }

    private static void use(ServerPlayer player, FaunaCreature dragon, ItemStack stack) {
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        var result = stack.getItem().interactLivingEntity(stack, player, dragon, InteractionHand.MAIN_HAND);
        if (!result.consumesAction()) notes.add(BuiltInRegistries.ITEM.getKey(stack.getItem()) + " was refused by " + dragon.getName().getString());
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
    }

    /** Records each dragon's saved data as it is now, then saves the world to disk. */
    private static void writeManifestAndSave(ServerLevel level, ServerPlayer player) throws IOException {
        List<String> lines = new ArrayList<>();
        for (var entry : dragons.entrySet()) {
            var entity = level.getEntity(entry.getValue());
            if (entity == null) {
                notes.add(entry.getKey() + ": gone before saving");
                continue;
            }
            lines.add(entry.getKey() + "\t" + entry.getValue() + "\t" + entity.saveWithoutId(new CompoundTag()));
        }
        notes.forEach(n -> lines.add("# " + n));
        Files.write(FMLPaths.GAMEDIR.get().resolve("removal-manifest.txt"), lines);
        level.getServer().saveEverything(false, true, true);
        BodAddon.LOGGER.info("Removal world maker: recorded {} dragons and saved the world. Notes: {}", dragons.size(), notes);
    }

    private static void finish(Minecraft mc) {
        if (finished) return;
        finished = true;
        if (mc.level != null) mc.level.disconnect();
        mc.disconnect();
        mc.stop();
    }

    private RemovalWorldMaker() {}
}
