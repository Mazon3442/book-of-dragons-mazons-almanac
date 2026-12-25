package local.bodaddon.smoke;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import local.bodaddon.BodAddon;
import local.bodaddon.Safeguard;
import local.bodaddon.SelfCheck;
import local.bodaddon.editor.DragonEdits;
import local.bodaddon.editor.EditAction;
import local.bodaddon.editor.EditorPayloads;
import local.bodaddon.stable.StablePayloads;
import local.bodaddon.stable.StableSignBlock;
import net.magister.bookofdragons.entity.ModEntities;
import net.magister.bookofdragons.entity.base.dragon.DragonBase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLConstructModEvent;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

/**
 * The client smoke test: {@code gradlew clientSmokeTest} starts the real game, makes a flat creative world, places every
 * Almanac block, spawns its creatures and a dragon, opens each of its screens, shows every item, and checks that nothing is
 * missing (models, textures, names) and that nothing the Almanac does logs a warning or an error. The game tests run on a
 * server with no screen, so this is the only automatic check of the Almanac's client side.
 *
 * <p>It only acts when the {@code bodaddon.smoke} system property is set, which only the {@code clientSmoke} run does. The
 * result goes to {@code smoke-result.txt} in the run folder, with screenshots beside it; the Gradle task reads it.
 */
public final class ClientSmokeTest {
    static final boolean ENABLED = Boolean.getBoolean("bodaddon.smoke");
    private static final String WORLD = "bodaddon-smoke";
    private static final long TIMEOUT_MS = 6 * 60 * 1000L;

    private static final List<String> problems = new CopyOnWriteArrayList<>();
    private static final List<String> passed = new ArrayList<>();
    private static boolean worldStarted;
    private static int ticksInWorld = -1;
    private static BlockPos origin;
    private static BlockPos signPos;
    private static UUID dragonId;
    private static volatile boolean finished;

    /** Listens from the very start, so warnings while models and textures load are caught too. */
    @EventBusSubscriber(modid = BodAddon.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class Startup {
        @SubscribeEvent
        public static void onConstruct(FMLConstructModEvent event) {
            if (!ENABLED) return;
            watchLog();
            Thread watchdog = new Thread(() -> {
                try {
                    Thread.sleep(TIMEOUT_MS);
                } catch (InterruptedException e) {
                    return;
                }
                // If the test finished but the game is stuck shutting down, keep its result; otherwise record the timeout.
                if (!finished) {
                    problems.add("Timed out after " + TIMEOUT_MS / 1000 + " seconds");
                    writeResult();
                }
                Runtime.getRuntime().halt(problems.isEmpty() ? 0 : 1);
            }, "bodaddon-smoke-watchdog");
            watchdog.setDaemon(true);
            watchdog.start();
        }
    }

    @EventBusSubscriber(modid = BodAddon.MOD_ID, value = Dist.CLIENT)
    public static final class InGame {
        @SubscribeEvent
        public static void onChat(net.neoforged.neoforge.client.event.ClientChatReceivedEvent event) {
            if (ENABLED && event.getMessage().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t) {
                chatKeys.add(t.getKey());
            }
        }

        @SubscribeEvent
        public static void onTick(ClientTickEvent.Post event) {
            if (!ENABLED || finished) return;
            Minecraft mc = Minecraft.getInstance();
            try {
                if (!worldStarted && mc.level == null && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
                    worldStarted = true;
                    startWorld(mc);
                } else if (mc.level != null && mc.player != null && mc.getSingleplayerServer() != null) {
                    mc.getToasts().clear();   // tutorial and advancement pop-ups would cover the screenshots
                    step(mc, ++ticksInWorld);
                }
            } catch (Throwable t) {
                fail("Smoke test step at tick " + ticksInWorld + " threw " + t);
                BodAddon.LOGGER.error("Smoke test step failed", t);
                finish(mc);
            }
        }
    }

    private static void startWorld(Minecraft mc) throws IOException {
        Path saves = FMLPaths.GAMEDIR.get().resolve("saves").resolve(WORLD);
        if (Files.exists(saves)) {
            try (Stream<Path> walk = Files.walk(saves)) {
                for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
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

    /** One client tick in the world. Each stage waits for the last one's packets and screens to arrive. */
    private static void step(Minecraft mc, int tick) {
        if (tick >= 150 && tick < 190) {
            // Positions follow the layout in DragonStudio: colors and parts are measured from the right edge.
            if (tick == 154 && expectScreen(mc, "DragonStudio", "studio", false)) {
                screenshot(mc, "studio-open");
                mc.screen.mouseClicked(mc.screen.width - 100, 191, 1); // menu of the whole dragon
            }
            if (tick == 156 && mc.screen != null) {
                mc.screen.mouseClicked(mc.screen.width - 85, 214, 0); // paint white
            }
            if (tick == 157 && mc.screen != null) mc.screen.mouseClicked(mc.screen.width - 100, 45, 0);
            if (tick == 158 && mc.screen != null) {
                Screen studio = mc.screen;
                screenshot(mc,"studio-color");
                int left=(studio.width-268)/2, top=(studio.height-226)/2;
                studio.mouseClicked(left+150,top+85,0);
                studio.mouseReleased(left+150,top+85,0);
                studio.mouseClicked(left+75,top+170,0); // orange
                studio.mouseClicked(left+230,top+170,0);
                int x = (studio.width - 89) / 2 + 14, y = (studio.height + 30) / 2 - 5;
                studio.mouseClicked(17,90,0); // fill
                studio.mouseClicked(x,y,0);
                studio.mouseClicked(studio.width - 100,45,0);
                studio.mouseClicked(left+15,top+170,0); // switch away before sampling
                studio.mouseClicked(left+230,top+170,0);
                studio.mouseClicked(17,167,0); // pick
                studio.mouseClicked(x,y,0);
                studio.mouseClicked(studio.width - 156,12,0); // undo fill
                studio.mouseClicked(17,42,0); // brush
                studio.mouseClicked(x, y, 0);
                studio.mouseDragged(x + 10, y, 0, 10, 0);
                studio.mouseReleased(x + 10, y, 0);
                studio.mouseClicked(studio.width - 156, 12, 0); // undo stroke
                studio.mouseClicked(studio.width - 134, 12, 0); // redo
                studio.mouseClicked(studio.width - 33, 12, 0); // save
            }
            if (tick == 170 && mc.screen != null) {
                screenshot(mc, "studio-painted");
                onServer(mc, (level, player) -> {
                    byte[] data = level.getEntity(dragonId).getPersistentData().getByteArray("bodaddon_paint");
                    try {
                        int[] paint = local.bodaddon.editor.DragonPaint.decode(data);
                        if (java.util.Arrays.stream(paint).noneMatch(p -> p == 0xff50acff)
                                || java.util.Arrays.stream(paint).noneMatch(p -> p == 0xffffffff))
                            fail("Missing brush stroke or white base on server");
                        else pass("Paint saved on dragon");
                    } catch (java.io.IOException ex) {
                        fail("Unreadable paint layer " + ex);
                    }
                });
                mc.screen.mouseClicked(mc.screen.width - 80, 204, 0); // isolate a single part
                mc.screen.mouseClicked(mc.screen.width - 100, 191, 1); // menu of the whole dragon
            }
            if (tick == 172 && mc.screen != null) mc.screen.mouseClicked(mc.screen.width - 85, 228, 0); // restore skin
            if (tick == 173 && mc.screen != null) {
                mc.screen.mouseClicked(mc.screen.width - 156, 12, 0); // undo restore
                mc.screen.mouseClicked(mc.screen.width - 134, 12, 0); // redo restore
            }
            if (tick == 174 && mc.screen != null) {
                screenshot(mc, "studio-reverted");
                mc.screen.mouseClicked(mc.screen.width - 33, 12, 0);
            }
            if (tick == 176 && mc.screen != null) mc.screen.mouseClicked(mc.screen.width - 25, 174, 0); // show all
            if (tick == 178 && mc.screen != null) {   // once the whole dragon is drawn again
                int x = (mc.screen.width - 89) / 2 - 96, y = (mc.screen.height + 30) / 2 + 6; // the near wing
                mc.screen.mouseClicked(mc.screen.width - 62, 153, 0); // white, which shows on every skin
                mc.screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_M, 0, 0); // mirror
                mc.screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_BRACKET, 0, 0);
                mc.screen.mouseClicked(x, y, 0);
                mc.screen.mouseDragged(x + 14, y, 0, 14, 0);
                mc.screen.mouseReleased(x + 14, y, 0);
            }
            if (tick >= 179 && tick <= 185 && mc.screen != null) {
                screenshot(mc, "studio-pose-" + (tick - 179));
                mc.screen.mouseClicked(50, mc.screen.height - 32, 0);
            }
            if (tick == 186) {
                onServer(mc, (level, player) -> {
                    if (level.getEntity(dragonId).getPersistentData().contains("bodaddon_paint"))
                        fail("Revert all did not remove paint");
                    else pass("Revert all removed custom skin with one part selected");
                });
                mc.setScreen(null);
            }
            return;
        }
        if (tick >= 190) tick -= 40;
        switch (tick) {
            case 40 -> onServer(mc, ClientSmokeTest::buildScene);
            case 100 -> {
                checkScene(mc);
                local.bodaddon.client.DragonCanvasCheck.check(mc.level);
                pass("Studio model, part selection and UV map for every dragon");
                screenshot(mc, "world");
            }
            case 110 -> onServer(mc, (level, player) -> {
                DragonBase dragon = (DragonBase) level.getEntity(dragonId);
                DragonEdits.handle(player, new EditorPayloads.Act(dragon.getId(), EditAction.SET_HEALTH, 0, dragon.getMaxHealth()));
            });
            // The editor stays open while each tab is shown and photographed (the README's editor pictures come from these).
            case 140 -> {
                if (expectScreen(mc, "DragonEditorScreen", "editor", false)) editorTab(mc, "VITALS");
            }
            case 142 -> { screenshot(mc, "editor-vitals"); editorTab(mc, "PERSONALITY"); }
            case 144 -> { screenshot(mc, "editor-mind"); editorTab(mc, "VARIANTS"); }
            case 147 -> { screenshot(mc, "editor-variants"); editorTab(mc, "SOCIAL"); }
            case 149 -> {
                screenshot(mc, "editor-social");
                editorTab(mc, "BOND");
                pass("every editor tab opens");
                mc.screen.children().stream().filter(w -> w instanceof net.minecraft.client.gui.components.AbstractButton b
                    && b.getMessage().getString().equals("Advanced Paint"))
                    .findFirst().ifPresent(w -> ((net.minecraft.client.gui.components.AbstractButton) w).onPress());
            }
            case 150 -> onServer(mc, (level, player) -> {
                DragonBase dragon = (DragonBase) level.getEntity(dragonId);
                player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(local.bodaddon.ModItems.SKETCHBOOK.get()));
                player.interactOn(dragon, InteractionHand.OFF_HAND);
            });
            case 165 -> {
                if (mc.screen != null) {
                    screenshot(mc, "sketchbook");
                    mc.screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT, 0, 0);
                }
            }
            case 169 -> screenshot(mc, "sketchbook-turn");
            case 180 -> {
                if (mc.screen != null && mc.screen.getClass().getSimpleName().equals("SketchbookScreen")) {
                    screenshot(mc, "sketchbook-before-bookmark");
                    mc.screen.children().stream()
                        .filter(net.minecraft.client.gui.components.AbstractButton.class::isInstance)
                        .map(net.minecraft.client.gui.components.AbstractButton.class::cast)
                        .filter(button -> button.getMessage().equals(Component.translatable("bodaddon.sketchbook.bookmark")))
                        .findFirst().ifPresentOrElse(button -> button.onPress(), () -> fail("Missing sketchbook bookmark"));
                } else fail("Sketchbook did not open");
            }
            case 184 -> screenshot(mc, "sketchbook-bookmark");
            case 194 -> {
                screenshot(mc, "sketchbook-saves");
                if (mc.screen != null) mc.screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE, 0, 0);
            }
            case 199 -> screenshot(mc, "sketchbook-return");
            case 208 -> expectScreen(mc, "SketchbookScreen", "sketchbook-restored");
            case 209 -> onServer(mc, (level, player) -> StablePayloads.sendOpen(player, signPos, "Smoke"));
            case 234 -> expectScreen(mc, "StableNameScreen", "stable-sign");
            case 235 -> mc.setScreen(new ItemGallery());
            case 250 -> {
                screenshot(mc, "items");
                mc.setScreen(null);
                checkModelsAndNames(mc);
                checkSpatialGui();
                checkStillOn();
            }
            case 251 -> onServer(mc, ClientSmokeTest::buildWoodRow);
            case 258 -> {
                screenshot(mc, "woods");
                onServer(mc, (level, player) ->
                    player.teleportTo(level, origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, 0.0F, 25.0F));
            }
            case 260 -> onServer(mc, ClientSmokeTest::spawnGrudgeDragons);
            case 610 -> {
                // Face both dragons and open the chat, which keeps the warnings on screen after they would have faded.
                mc.player.setYRot(0.0F);
                mc.player.setXRot(20.0F);
                mc.setScreen(new net.minecraft.client.gui.screens.ChatScreen(""));
            }
            case 620 -> {
                checkGrudgeWarnings();
                screenshot(mc, "grudge");
                mc.setScreen(null);
                finish(mc);
            }
            default -> {
                // Punch each free-roaming dragon by hand, the way a player would by accident, a few times seconds apart.
                if (tick >= GRUDGE_FIRST_HIT && tick < GRUDGE_FIRST_HIT + GRUDGE_ROUNDS * GRUDGE_ROUND) {
                    int phase = (tick - GRUDGE_FIRST_HIT) % GRUDGE_ROUND;
                    if (phase == 0) onServer(mc, ClientSmokeTest::bringGrudgeDragonsClose);
                    else if (phase == 5) punch(mc, GrudgeDragon.TIMID);
                    else if (phase == 30) punch(mc, GrudgeDragon.FIERCE);
                    else if (phase == GRUDGE_ROUND - 1) onServer(mc, ClientSmokeTest::logGrudges);
                }
            }
        }
    }

    private static final int GRUDGE_FIRST_HIT = 280;
    private static final int GRUDGE_ROUND = 60;
    private static final int GRUDGE_ROUNDS = 4;
    private static final List<String> chatKeys = new CopyOnWriteArrayList<>();

    /**
     * Two tamed dragons with their minds running, so FAUNA itself decides how each feels about being hit. In FAUNA 1.3 a hit
     * mostly frightens a Terrible Terror (fear 0.3 to 0.4 after the first hit, depending on the personality it spawned with)
     * and enrages a Monstrous Nightmare (anger about 0.65 from the first hit).
     */
    private enum GrudgeDragon {
        TIMID(-2.5, "bodaddon.grudge.afraid"), FIERCE(3.5, "bodaddon.grudge.angry");

        final double offsetX;
        final String expected;
        UUID id;
        int hits;
        float peak;
        final List<String> log = new ArrayList<>();

        GrudgeDragon(double offsetX, String expected) {
            this.offsetX = offsetX;
            this.expected = expected;
        }

        EntityType<? extends DragonBase> type() {
            return this == TIMID ? ModEntities.TERRIBLE_TERROR.get() : ModEntities.MONSTROUSNIGHTMARE.get();
        }
    }

    private static void spawnGrudgeDragons(ServerLevel level, ServerPlayer player) {
        for (GrudgeDragon which : GrudgeDragon.values()) {
            DragonBase dragon = which.type().create(level);
            dragon.moveTo(origin.getX() + which.offsetX, origin.getY(), origin.getZ() + 2.5);
            dragon.finalizeSpawn(level, level.getCurrentDifficultyAt(dragon.blockPosition()), MobSpawnType.COMMAND, null);
            level.addFreshEntity(dragon);
            dragon.adopt(player.getUUID());
            which.id = dragon.getUUID();
        }
    }

    /** Puts each dragon back within reach (they move about between hits) and heals it, so it never dies of the test. */
    private static void bringGrudgeDragonsClose(ServerLevel level, ServerPlayer player) {
        for (GrudgeDragon which : GrudgeDragon.values()) {
            if (!(level.getEntity(which.id) instanceof DragonBase dragon)) {
                fail("The " + which + " grudge test dragon is gone");
                continue;
            }
            dragon.teleportTo(player.getX() + which.offsetX, player.getY(), player.getZ() + 2.5);
            dragon.setHealth(dragon.getMaxHealth());
        }
    }

    private static void punch(Minecraft mc, GrudgeDragon which) {
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!entity.getUUID().equals(which.id)) continue;
            mc.player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, entity.getEyePosition());
            mc.gameMode.attack(mc.player, entity);
            mc.player.swing(InteractionHand.MAIN_HAND);
            which.hits++;
            return;
        }
        fail("The " + which + " grudge test dragon did not reach the client to be hit");
    }

    private static void logGrudges(ServerLevel level, ServerPlayer player) {
        for (GrudgeDragon which : GrudgeDragon.values()) {
            if (!(level.getEntity(which.id) instanceof DragonBase dragon) || dragon.faunaMind() == null) continue;
            var opinion = dragon.faunaMind().knowledge().social().remembered(player.getUUID());
            which.peak = Math.max(which.peak, Math.max(opinion.anger(), opinion.fear()));
            String line = String.format(java.util.Locale.ROOT, "%s after %d hit(s): anger %.2f, fear %.2f, like %.2f, tame %s, warned %s",
                which.type().getDescription().getString(), which.hits, opinion.anger(), opinion.fear(), opinion.like(),
                dragon.isTame(), chatKeys.contains(which.expected));
            which.log.add(line);
            BodAddon.LOGGER.info("Smoke test grudge {}", line);
        }
    }

    /**
     * However many hits follow, the owner hears at most one warning per dragon, with the right feeling: one if its grudge
     * clearly passed the warning line, none if it clearly stayed below. Feelings are sampled between checks, so a peak within
     * 0.05 of the line may go either way.
     */
    private static void checkGrudgeWarnings() {
        float line = local.bodaddon.dragon.GrudgeWarnings.WARN_AT;
        for (GrudgeDragon which : GrudgeDragon.values()) {
            which.log.forEach(entry -> passed.add("grudge: " + entry));
            String name = which.type().getDescription().getString();
            long heard = chatKeys.stream().filter(which.expected::equals).count();
            String what = String.format(java.util.Locale.ROOT, "%d \"%s\" warning(s) for the %s, whose grudge peaked at %.2f (line %.2f)",
                heard, which.expected, name, which.peak, line);
            if (which.hits == 0) fail("The " + name + " grudge test dragon was never hit");
            else if (heard > 1) fail(what + ": repeated");
            else if (heard == 0 && which.peak >= line + 0.05F) fail(what + ": missed");
            else if (heard == 1 && which.peak < line - 0.05F) fail(what + ": too early");
            else pass("grudge: " + what);
        }
        if (chatKeys.stream().noneMatch(k -> k.startsWith("bodaddon.grudge."))) fail("No grudge warning reached the chat at all");
    }

    private interface ServerStep {
        void run(ServerLevel level, ServerPlayer player);
    }

    private static void onServer(Minecraft mc, ServerStep step) {
        var server = mc.getSingleplayerServer();
        UUID me = mc.player.getUUID();
        server.execute(() -> {
            try {
                ServerPlayer player = server.getPlayerList().getPlayer(me);
                step.run(player.serverLevel(), player);
            } catch (Throwable t) {
                fail("Server-side step threw " + t);
                BodAddon.LOGGER.error("Smoke test server step failed", t);
            }
        });
    }

    /** Every Almanac block in a row, every Almanac creature, and a tamed dragon right in front of the player. */
    private static void buildScene(ServerLevel level, ServerPlayer player) {
        origin = player.blockPosition();
        player.teleportTo(level, origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, 0.0F, 25.0F);
        int x = -6;
        for (Block block : ours(BuiltInRegistries.BLOCK)) {
            BlockPos pos = origin.offset(x, 0, 6);
            BlockState state = block.defaultBlockState();
            if (block instanceof StableSignBlock) {
                state = state.setValue(StableSignBlock.MOUNT, StableSignBlock.Mount.FLOOR).setValue(StableSignBlock.FACING, Direction.NORTH);
                signPos = pos;
            }
            level.setBlock(pos.below(), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
            level.setBlock(pos, state, 2 | 16);
            x += 2;
        }
        if (signPos == null) fail("The Stable Sign block was not found in the registry");
        int z = 4;
        for (EntityType<?> type : ours(BuiltInRegistries.ENTITY_TYPE)) {
            Entity entity = type.create(level);
            if (entity == null) {
                fail("Could not create " + BuiltInRegistries.ENTITY_TYPE.getKey(type));
                continue;
            }
            entity.moveTo(origin.getX() + 4.5, origin.getY(), origin.getZ() + z++);
            if (entity instanceof net.minecraft.world.entity.Mob mob) mob.setNoAi(true);
            level.addFreshEntity(entity);
        }
        DragonBase dragon = ModEntities.TERRIBLE_TERROR.get().create(level);
        dragon.moveTo(origin.getX() + 0.5, origin.getY(), origin.getZ() + 2.5);
        dragon.finalizeSpawn(level, level.getCurrentDifficultyAt(dragon.blockPosition()), MobSpawnType.COMMAND, null);
        dragon.setNoAi(true);
        level.addFreshEntity(dragon);
        dragon.adopt(player.getUUID());
        dragon.setBond(player.getUUID(), 1000);
        dragonId = dragon.getUUID();
    }

    /**
     * Every wood's Feeding Trough, with that wood's Stable Sign in front of it carrying the wood's name, in a row north of the
     * scene, and the player turned to face it for the "woods" screenshot: a look at every wood's textures and sign lettering.
     */
    private static void buildWoodRow(ServerLevel level, ServerPlayer player) {
        int x = -11;
        for (local.bodaddon.Wood wood : local.bodaddon.Wood.values()) {
            BlockPos foot = origin.offset(x, 0, -16);
            var trough = local.bodaddon.ModBlocks.FEEDING_TROUGHS.get(wood).get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING, Direction.NORTH);
            level.setBlock(foot, trough, 2);
            level.setBlock(foot.east(), trough.setValue(local.bodaddon.trough.FeedingTroughBlock.PART,
                net.minecraft.world.level.block.state.properties.BedPart.HEAD), 2);
            BlockPos sign = origin.offset(x, 0, -14);
            level.setBlock(sign, local.bodaddon.ModBlocks.STABLE_SIGNS.get(wood).get().defaultBlockState()
                .setValue(StableSignBlock.MOUNT, StableSignBlock.Mount.FLOOR).setValue(StableSignBlock.FACING, Direction.SOUTH), 2);
            if (level.getBlockEntity(sign) instanceof local.bodaddon.stable.StableSignBlockEntity entity) {
                String name = wood.getSerializedName().replace('_', ' ');
                entity.setName(Character.toUpperCase(name.charAt(0)) + name.substring(1));
                entity.setOwner("Dev");
            } else {
                fail("The " + wood.getSerializedName() + " Stable Sign has no block entity");
            }
            x += 2;
        }
        player.teleportTo(level, origin.getX() - 0.5, origin.getY() + 1, origin.getZ() - 1.5, 180.0F, 16.0F);
    }

    private static void checkScene(Minecraft mc) {
        int shown = 0;
        for (Entity entity : mc.level.entitiesForRendering()) {
            ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
            if (!BodAddon.MOD_ID.equals(id.getNamespace())) continue;
            shown++;
            ResourceLocation texture = mc.getEntityRenderDispatcher().getRenderer(entity).getTextureLocation(entity);
            if (mc.getResourceManager().getResource(texture).isEmpty()) fail("Texture " + texture + " for " + id + " is missing");
        }
        if (shown < ours(BuiltInRegistries.ENTITY_TYPE).size()) fail("Only " + shown + " Almanac creatures reached the client");
        else pass("creatures render with their textures");
        boolean dragonShown = false;
        for (Entity entity : mc.level.entitiesForRendering()) dragonShown |= entity.getUUID().equals(dragonId);
        if (!dragonShown) fail("The dragon did not reach the client");
    }

    /** {@code type} is the simple name of one of our screens in the client package (some are not public). */
    private static void expectScreen(Minecraft mc, String type, String name) {
        expectScreen(mc, type, name, true);
    }

    /** Whether the screen is open; {@code close} closes it after its screenshot. */
    private static boolean expectScreen(Minecraft mc, String type, String name, boolean close) {
        boolean open = mc.screen != null && mc.screen.getClass().getName().equals("local.bodaddon.client." + type);
        if (open) {
            pass(name + " screen opens");
            screenshot(mc, name);
        } else {
            fail("Expected the " + name + " screen, but the screen is " + (mc.screen == null ? "none" : mc.screen.getClass().getName()));
        }
        if (close || !open) mc.setScreen(null);
        return open;
    }

    /** Switches the open Dragon Editor to a tab, as clicking its ribbon would. The tabs are private to the screen. */
    private static void editorTab(Minecraft mc, String tab) {
        if (mc.screen == null || !mc.screen.getClass().getSimpleName().equals("DragonEditorScreen")) {
            fail("The Dragon Editor closed before its " + tab + " tab was shown");
            return;
        }
        try {
            Class<?> tabs = Class.forName("local.bodaddon.client.DragonEditorScreen$Tab");
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object value = Enum.valueOf((Class) tabs, tab);
            var select = mc.screen.getClass().getDeclaredMethod("selectTab", tabs);
            select.setAccessible(true);
            select.invoke(mc.screen, value);
        } catch (ReflectiveOperationException e) {
            fail("Could not switch the Dragon Editor to its " + tab + " tab: " + e);
        }
    }

    /** Every item and block has a model, every model has its textures, and everything has a name. */
    private static void checkModelsAndNames(Minecraft mc) {
        ResourceLocation missing = MissingTextureAtlasSprite.getLocation();
        BakedModel missingModel = mc.getModelManager().getMissingModel();
        RandomSource random = RandomSource.create(0);
        int checked = 0;
        for (Item item : ours(BuiltInRegistries.ITEM)) {
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
            BakedModel model = mc.getItemRenderer().getModel(new ItemStack(item), mc.level, null, 0);
            if (model == missingModel) fail("Item " + id + " has no model");
            else if (usesMissingTexture(model, null, random, missing)) fail("Item " + id + " uses a missing texture");
            if (!I18n.exists(item.getDescriptionId())) fail("Item " + id + " has no name (" + item.getDescriptionId() + ")");
            checked++;
        }
        for (Block block : ours(BuiltInRegistries.BLOCK)) {
            ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                if (state.getRenderShape() != RenderShape.MODEL) continue;
                BakedModel model = mc.getBlockRenderer().getBlockModel(state);
                if (model == missingModel) fail("Block state " + state + " has no model");
                else if (usesMissingTexture(model, state, random, missing)) fail("Block state " + state + " uses a missing texture");
            }
            if (!I18n.exists(block.getDescriptionId())) fail("Block " + id + " has no name (" + block.getDescriptionId() + ")");
            checked++;
        }
        for (EntityType<?> type : ours(BuiltInRegistries.ENTITY_TYPE)) {
            if (!I18n.exists(type.getDescriptionId())) fail("Creature " + BuiltInRegistries.ENTITY_TYPE.getKey(type) + " has no name");
        }
        for (var effect : ours(BuiltInRegistries.MOB_EFFECT)) {
            if (!I18n.exists(effect.getDescriptionId())) fail("Effect " + BuiltInRegistries.MOB_EFFECT.getKey(effect) + " has no name");
        }
        pass(checked + " items and blocks have models, textures and names");
    }

    private static boolean usesMissingTexture(BakedModel model, BlockState state, RandomSource random, ResourceLocation missing) {
        if (model.getParticleIcon().contents().name().equals(missing)) return true;
        List<Direction> sides = new ArrayList<>(List.of(Direction.values()));
        sides.add(null);
        for (Direction side : sides) {
            for (var quad : model.getQuads(state, side, random)) {
                if (quad.getSprite().contents().name().equals(missing)) return true;
            }
        }
        return false;
    }

    /** With Spatial GUI installed, every one of our hooks into it must have attached. */
    private static void checkSpatialGui() {
        if (!ModList.get().isLoaded("spatial_gui")) {
            pass("Spatial GUI not installed: hooks not checked (run with -PwithSpatialGui)");
            return;
        }
        try {
            local.bodaddon.SpatialHookCheck.loadTargets();
            List<String> missing = local.bodaddon.SpatialHookCheck.missing(FMLPaths.GAMEDIR.get().resolve(".mixin.out").resolve("class"));
            if (missing.isEmpty()) {
                String version = ModList.get().getModContainerById("spatial_gui").map(c -> c.getModInfo().getVersion().toString()).orElse("?");
                pass("all 5 Spatial GUI " + version + " hooks attached");
            } else {
                missing.forEach(m -> fail("Spatial GUI hook: " + m));
            }
        } catch (ReflectiveOperationException | IOException e) {
            fail("Could not check the Spatial GUI hooks: " + e);
        }
    }

    /** The startup check found everything, and no feature was switched off while the smoke test played. */
    private static void checkStillOn() {
        for (Safeguard.Feature feature : Safeguard.Feature.values()) {
            if (!Safeguard.isOn(feature)) fail("The Safeguard switched off " + feature.label);
        }
        try {
            var report = SelfCheck.check(false, ModList.get().isLoaded("beyondthebond"));
            if (!report.missing().isEmpty()) fail("Startup check found missing uses: " + report.missing());
            else pass("startup check found all " + report.checked() + " uses");
        } catch (IOException e) {
            fail("Startup check could not run: " + e);
        }
    }

    /** Draws every Almanac item, so their models and any special renderers run. */
    private static final class ItemGallery extends Screen {
        ItemGallery() { super(Component.literal("Almanac items")); }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            super.render(graphics, mouseX, mouseY, partialTick);
            int i = 0;
            for (Item item : ours(BuiltInRegistries.ITEM)) {
                int x = 20 + (i % 12) * 24;
                int y = 20 + (i / 12) * 24;
                graphics.renderItem(new ItemStack(item), x, y);
                i++;
            }
        }
    }

    private static <T> List<T> ours(net.minecraft.core.Registry<T> registry) {
        List<T> out = new ArrayList<>();
        for (var entry : registry.entrySet()) {
            if (entry.getKey().location().getNamespace().equals(BodAddon.MOD_ID)) out.add(entry.getValue());
        }
        out.sort(Comparator.comparing(t -> registry.getKey(t).toString()));
        return out;
    }

    private static void screenshot(Minecraft mc, String name) {
        Screenshot.grab(FMLPaths.GAMEDIR.get().toFile(), "bodaddon-smoke-" + name + ".png", mc.getMainRenderTarget(), msg -> { });
    }

    /** Fails on any warning or error that mentions the Almanac, from any logger: missing models and textures, mixin problems, our own. */
    private static void watchLog() {
        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        AbstractAppender appender = new AbstractAppender("BodAddonSmoke", null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                if (!event.getLevel().isMoreSpecificThan(Level.WARN)) return;
                String text = event.getMessage().getFormattedMessage();
                Throwable thrown = event.getThrown();
                String all = text + (thrown == null ? "" : " " + thrown);
                if (thrown != null) for (StackTraceElement e : thrown.getStackTrace()) all += " " + e.getClassName();
                if (all.contains(BodAddon.MOD_ID) && !text.startsWith("Smoke test")) {
                    problems.add("Log " + event.getLevel() + " from " + event.getLoggerName() + ": " + all);
                }
            }
        };
        appender.start();
        context.getConfiguration().getRootLogger().addAppender(appender, Level.WARN, null);
        context.getConfiguration().getLoggers().values().forEach(logger -> logger.addAppender(appender, Level.WARN, null));
        context.updateLoggers();
    }

    private static void pass(String what) {
        passed.add(what);
        BodAddon.LOGGER.info("Smoke test: {}", what);
    }

    private static void fail(String what) {
        problems.add(what);
        BodAddon.LOGGER.info("Smoke test problem: {}", what);
    }

    private static void finish(Minecraft mc) {
        if (finished) return;
        finished = true;
        writeResult();
        // Save and quit the way the pause menu does, so the built-in server shuts down cleanly, then close the game.
        if (mc.level != null) mc.level.disconnect();
        mc.disconnect();
        mc.stop();
    }

    private static synchronized void writeResult() {
        StringBuilder out = new StringBuilder(problems.isEmpty() ? "PASS\n" : "FAIL\n");
        problems.forEach(p -> out.append("problem: ").append(p).append('\n'));
        passed.forEach(p -> out.append("ok: ").append(p).append('\n'));
        try {
            Files.writeString(FMLPaths.GAMEDIR.get().resolve("smoke-result.txt"), out.toString());
        } catch (IOException e) {
            BodAddon.LOGGER.error("Smoke test could not write its result", e);
        }
    }

    private ClientSmokeTest() {}
}
