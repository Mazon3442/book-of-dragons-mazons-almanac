package local.bodaddonprobe;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

/**
 * Test only, never shipped. Opens the world {@code removalMake} saved with Mazon's Almanac, in a game without the Almanac,
 * and checks that every dragon listed in removal-manifest.txt is still there, and what changed in its saved data. The
 * result goes to removal-result.txt and the game quits.
 */
@Mod("bodaddonprobe")
public final class RemovalProbe {
    static final String WORLD = "bodaddon-removal";
    private static final int GIVE_UP_TICK = 600;
    /** A dragon's looks and genes: these must come back exactly as they were saved, or the dragon was corrupted. */
    private static final List<String> GENETICS = List.of("Genotype", "PaletteDraws", "Draws", "Genetics");
    /** What the dragon carries or is under that may name Almanac things, reported so the losses are known. */
    private static final List<String> CARRIED = List.of("Inventory", "active_effects", "ArmorItems", "HandItems", "Passengers");

    private static final List<String> logProblems = new CopyOnWriteArrayList<>();
    private static boolean opened;
    private static int ticksInWorld = -1;
    private static boolean finished;
    private static String lastScreen = "";

    public RemovalProbe(IEventBus modBus) {
        if (!"check".equals(System.getProperty("bodaddon.removal"))) return;
        watchLog();
        NeoForge.EVENT_BUS.addListener(RemovalProbe::onTick);
    }

    private static void onTick(ClientTickEvent.Post event) {
        if (finished) return;
        Minecraft mc = Minecraft.getInstance();
        try {
            String screen = mc.screen == null ? "none" : mc.screen.getClass().getName();
            if (!screen.equals(lastScreen)) {
                log("screen: " + screen + (mc.screen == null ? "" : " \"" + mc.screen.getTitle().getString() + "\""));
                lastScreen = screen;
            }
            if (!opened && mc.level == null && mc.screen instanceof TitleScreen) {
                opened = true;
                mc.createWorldOpenFlows().openWorld(WORLD, () -> finish(mc, List.of("The world could not be opened")));
            } else if (opened && mc.level == null && mc.screen != null && !(mc.screen instanceof TitleScreen)) {
                pressProceed(mc);
            } else if (mc.level != null && mc.getSingleplayerServer() != null) {
                ticksInWorld++;
                if (ticksInWorld % 20 == 0 || ticksInWorld >= GIVE_UP_TICK) check(mc);
            }
        } catch (Throwable t) {
            finish(mc, List.of("Probe threw " + t));
        }
    }

    /** Loading a world whose mods are missing asks for confirmation: answer the way a player keeping their world would. */
    private static void pressProceed(Minecraft mc) {
        for (var child : mc.screen.children()) {
            if (!(child instanceof Button button)) continue;
            String label = button.getMessage().getString().toLowerCase();
            if (label.contains("cancel") || label.contains("back to") || label.contains("quit") || label.contains("title")) continue;
            if (label.contains("load") || label.contains("continue") || label.contains("proceed") || label.contains("yes")) {
                log("pressing \"" + button.getMessage().getString() + "\" on " + mc.screen.getClass().getSimpleName());
                button.onPress();
                return;
            }
        }
    }

    private static void check(Minecraft mc) throws IOException {
        Map<UUID, String[]> manifest = readManifest();
        var server = mc.getSingleplayerServer();
        ServerLevel level = server.overworld();
        Map<UUID, Entity> found = new LinkedHashMap<>();
        for (UUID id : manifest.keySet()) {
            Entity entity = level.getEntity(id);
            if (entity != null) found.put(id, entity);
        }
        if (found.size() < manifest.size() && ticksInWorld < GIVE_UP_TICK) return;
        int waited = ticksInWorld;
        server.execute(() -> {
            List<String> out = new ArrayList<>();
            int missing = 0;
            int corrupted = 0;
            for (var entry : manifest.entrySet()) {
                String label = entry.getValue()[0];
                Entity entity = found.get(entry.getKey());
                if (entity == null) {
                    missing++;
                    out.add("DELETED " + label + " " + entry.getKey());
                    continue;
                }
                try {
                    CompoundTag before = TagParser.parseTag(entry.getValue()[1]);
                    CompoundTag after = entity.saveWithoutId(new CompoundTag());
                    List<String> changed = new ArrayList<>();
                    for (String key : GENETICS) {
                        if (before.contains(key) && !before.get(key).equals(after.get(key))) changed.add(key);
                    }
                    if (!changed.isEmpty()) corrupted++;
                    out.add((changed.isEmpty() ? "intact " : "CORRUPTED ") + label + (changed.isEmpty() ? "" : ": " + changed + " changed"));
                    for (String key : CARRIED) {
                        Tag was = before.get(key);
                        Tag now = after.get(key);
                        if (was != null && !was.equals(now)) out.add("    lost with the Almanac: " + key + " " + shorten(was) + " -> " + (now == null ? "none" : shorten(now)));
                    }
                } catch (Exception e) {
                    corrupted++;
                    out.add("CORRUPTED " + label + ": could not compare: " + e);
                }
            }
            List<String> result = new ArrayList<>();
            result.add(missing == 0 && corrupted == 0 ? "PASS" : "FAIL");
            result.add(found.size() + " of " + manifest.size() + " dragons loaded without the Almanac, after " + waited + " ticks; "
                + corrupted + " with changed genetics");
            result.addAll(out);
            logProblems.forEach(p -> result.add("log: " + p));
            mc.execute(() -> finish(mc, result));
        });
        ticksInWorld = Integer.MIN_VALUE / 2;   // wait for the server-side comparison
    }

    private static String shorten(Tag tag) {
        String s = tag.toString();
        return s.length() > 160 ? s.substring(0, 160) + "..." : s;
    }

    /** removal-manifest.txt: one dragon per line, label TAB uuid TAB its saved data as written just before the world was saved. */
    private static Map<UUID, String[]> readManifest() throws IOException {
        Map<UUID, String[]> out = new LinkedHashMap<>();
        for (String line : Files.readAllLines(FMLPaths.GAMEDIR.get().resolve("removal-manifest.txt"))) {
            String[] parts = line.split("\t", 3);
            if (parts.length == 3) out.put(UUID.fromString(parts[1]), new String[] {parts[0], parts[2]});
        }
        return out;
    }

    private static void finish(Minecraft mc, List<String> result) {
        if (finished) return;
        finished = true;
        try {
            Files.write(FMLPaths.GAMEDIR.get().resolve("removal-result.txt"), result);
        } catch (IOException e) {
            log("could not write the result: " + e);
        }
        result.forEach(RemovalProbe::log);
        if (mc.level != null) mc.level.disconnect();
        mc.disconnect();
        mc.stop();
    }

    private static void log(String line) {
        LogManager.getLogger("RemovalProbe").info("Removal probe: {}", line);
    }

    /** Catches every warning or error about entities, dragons or the engine while the world loads without the Almanac. */
    private static void watchLog() {
        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        var appender = new AbstractAppender("RemovalProbe", null, null, false, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                if (!event.getLevel().isMoreSpecificThan(Level.WARN)) return;
                String text = event.getMessage().getFormattedMessage();
                String all = (event.getLoggerName() + " " + text + " " + event.getThrown()).toLowerCase();
                if (all.contains("entit") || all.contains("dragon") || all.contains("bookofdragons") || all.contains("liberanimalium")
                    || all.contains("bodaddon") || all.contains("registry") || all.contains("chunk")) {
                    logProblems.add(event.getLevel() + " " + event.getLoggerName() + ": " + (text.length() > 300 ? text.substring(0, 300) : text)
                        + (event.getThrown() != null ? " [" + event.getThrown() + "]" : ""));
                }
            }
        };
        appender.start();
        context.getConfiguration().addAppender(appender);
        context.getConfiguration().getLoggers().values().forEach(logger -> logger.addAppender(appender, Level.WARN, null));
        context.getConfiguration().getRootLogger().addAppender(appender, Level.WARN, null);
        context.updateLoggers();
    }
}
