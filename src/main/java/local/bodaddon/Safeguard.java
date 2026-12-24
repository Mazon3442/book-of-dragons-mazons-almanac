package local.bodaddon;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * Keeps one broken feature from breaking the game.
 *
 * <p>The Almanac reaches into Book of Dragons and the FAUNA Engine, which change often. If an update removes or changes
 * something a feature calls, the error surfaces inside a dragon's or a block's tick, and a tick error crashes the world, and
 * crashes it again on every load. So every feature runs through here: the first time it throws, it is turned off until the
 * game restarts, the error is logged once with the installed versions, and operators are told in chat. Everything else keeps
 * running.
 */
public final class Safeguard {
    public enum Feature {
        STABLE_PLATE("Stable Plate"),
        SAGEFRUIT("Sagefruit friendships"),
        EELS("Eel fear"),
        CHEST_FEEDING("Chest feeding"),
        DRAGON_NIP("Dragon Nip"),
        DRAGON_CARE("Dragon Treat and Poultice"),
        TROUGH("Feeding Trough"),
        REPELLENT("Dragon Repellent"),
        RATINGS("Stat ratings"),
        EDITOR("Dragon Editor and Sketchbook"),
        PAINTING("Dragon painting"),
        MAKING_PEACE("Making peace"),
        GRUDGE_WARNINGS("Grudge warnings"),
        MIND_REPAIR("Mind repair"),
        BEYOND_THE_BOND("Beyond the Bond support");

        public final String label;

        Feature(String label) { this.label = label; }
    }

    private static final Set<Feature> OFF = ConcurrentHashMap.newKeySet();

    public static boolean isOn(Feature feature) {
        return !OFF.contains(feature);
    }

    public static void run(Feature feature, Runnable body) {
        if (OFF.contains(feature)) return;
        try {
            body.run();
        } catch (LinkageError | RuntimeException e) {
            trip(feature, e);
        }
    }

    /**
     * Like {@link #run(Feature, Runnable)}, but once the feature is off, {@code whenOff} runs instead: a best-effort way to undo
     * what the feature left on a dragon. Its own errors are swallowed, since it is already the fallback.
     */
    public static void run(Feature feature, Runnable body, Runnable whenOff) {
        if (OFF.contains(feature)) {
            try {
                whenOff.run();
            } catch (LinkageError | RuntimeException ignored) {
                // nothing more can be done; the feature is already off
            }
            return;
        }
        run(feature, body);
    }

    public static <T> T call(Feature feature, Supplier<T> body, T fallback) {
        if (OFF.contains(feature)) return fallback;
        try {
            return body.get();
        } catch (LinkageError | RuntimeException e) {
            trip(feature, e);
            return fallback;
        }
    }

    /**
     * Switches a feature off before it ever runs, as the startup check does when something it needs is missing. Operators hear
     * about it when they join.
     */
    public static void disable(Feature feature, String why) {
        if (!OFF.add(feature)) return;
        BodAddon.LOGGER.error("Mazon's Almanac turned off \"{}\" because {}. This happens when Book of Dragons {} or FAUNA Engine {}{} "
                + "changed something the Almanac relies on. The rest of the mod keeps running. Please report this with your log.",
            feature.label, why, version("bookofdragons"), version("faunaengine"),
            ModList.get().isLoaded("beyondthebond") ? " (with Beyond the Bond " + version("beyondthebond") + ")" : "");
    }

    /** Tells an operator who joins which features are off, so a quietly disabled feature is never a mystery. */
    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (OFF.isEmpty() || !(event.getEntity() instanceof ServerPlayer player) || !player.hasPermissions(2)) return;
        for (Feature feature : Feature.values()) {
            if (OFF.contains(feature)) {
                player.sendSystemMessage(Component.translatable("bodaddon.safeguard.off", feature.label).withStyle(ChatFormatting.RED));
            }
        }
    }

    private static void trip(Feature feature, Throwable error) {
        if (!OFF.add(feature)) return;
        BodAddon.LOGGER.error("Mazon's Almanac turned off \"{}\" until the game restarts, because it hit an error with "
                + "Book of Dragons {} and FAUNA Engine {}{}. The rest of the mod keeps running. Please report this with your log.",
            feature.label, version("bookofdragons"), version("faunaengine"),
            ModList.get().isLoaded("beyondthebond") ? " (with Beyond the Bond " + version("beyondthebond") + ")" : "", error);
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        Component notice = Component.translatable("bodaddon.safeguard.off", feature.label).withStyle(ChatFormatting.RED);
        server.execute(() -> {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (player.hasPermissions(2)) player.sendSystemMessage(notice);
            }
        });
    }

    private static String version(String modId) {
        return ModList.get().getModContainerById(modId).map(c -> c.getModInfo().getVersion().toString()).orElse("(missing)");
    }

    /** Test hook: turns every feature back on. */
    public static void resetForTests() {
        OFF.clear();
    }

    private Safeguard() {}
}
