package local.bodaddon;

import com.google.common.collect.MapMaker;
import io.netty.buffer.ByteBuf;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import local.bodaddon.dragon.Dragons;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.magister.bookofdragons.entity.data.DragonType;
import net.magister.liberanimalium.body.stats.PrimaryAttribute;
import net.magister.liberanimalium.body.stats.Stats;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * Common config (config/bodaddon-common.toml, also editable from the mod list in game).
 *
 * <p>Trough reach, and the stat letter (S to D) of every dragon species. Every dragon has a 0-100 gene score per stat,
 * graded 75+ S, 60+ A, 45+ B, 30+ C, else D, and its species turns that score into the real stat. A chosen letter moves the
 * scores of the whole species so that its average dragon sits in the middle of that letter's band, keeping dragons different.
 */
public final class BodAddonConfig {
    public enum Rating {
        DEFAULT(-1), S(87), A(67), B(52), C(37), D(15);

        final int middle;

        Rating(int middle) { this.middle = middle; }
    }

    /** The gene score of an average dragon. */
    private static final int AVERAGE = 50;
    /** Dragons whose body already has the ratings, forgotten with the dragon. Told apart as objects: in singleplayer the client's copy equals the server's. */
    private static final Set<Entity> RATED = Collections.newSetFromMap(new MapMaker().weakKeys().makeMap());

    /** Species Book of Dragons lists but has not added yet. */
    private static final Set<String> NOT_YET_IN_GAME = Set.of("deathgripper", "stormcutter");

    private static final String KEY = "bodaddon.configuration.";

    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.DoubleValue TROUGH_RADIUS;
    public static final ModConfigSpec.DoubleValue STABLE_RADIUS;
    public static final ModConfigSpec.BooleanValue EEL_FEAR;
    public static final ModConfigSpec.BooleanValue GRUDGE_WARNINGS;
    public static final ModConfigSpec.IntValue CHEST_FEEDING_START;
    public static final ModConfigSpec.BooleanValue SKETCHBOOK_REQUIRE_BOND;
    private static final ModConfigSpec.IntValue[] SKETCHBOOK_BOND = new ModConfigSpec.IntValue[3];
    /**
     * Bond (0 to 100) the Sketchbook asks for a rarity: 0 COMMON, 1 UNCOMMON, 2 RARE, 3 VERY_RARE. Always 0 when the bond lock is
     * turned off. The server computes every lock from this, so the book's padlocks, choosing a look and Paste all follow it.
     */
    public static int sketchbookBond(int rarity) {
        if (rarity <= 0 || !SKETCHBOOK_REQUIRE_BOND.get()) return 0;
        return SKETCHBOOK_BOND[Math.min(rarity, 3) - 1].get();
    }

    private static final Map<DragonType, Map<PrimaryAttribute, ModConfigSpec.EnumValue<Rating>>> RATINGS = new EnumMap<>(DragonType.class);

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.translation(KEY + "trough").push("trough");
        TROUGH_RADIUS = b.comment("How far, in blocks, a feeding trough reaches for hungry dragons.")
            .translation(KEY + "trough.radius").defineInRange("radius", 16.0, 2.0, 64.0);
        b.pop();
        b.translation(KEY + "dragon_feeding").push("dragon_feeding");
        CHEST_FEEDING_START = b.comment("A tamed dragon with a chest starts eating from it when its food drops to this level (of 100), and keeps eating until it is full or the chest has nothing it will eat.")
            .translation(KEY + "dragon_feeding.start").defineInRange("start_eating_at", 70, 0, 99);
        b.pop();
        b.translation(KEY + "sketchbook").push("sketchbook");
        SKETCHBOOK_REQUIRE_BOND = b.comment("Whether the Sketchbook locks rarer colors and markings behind bond. Turn off to let owners pick any look",
                "for their dragon straight away, whatever its bond. The bond levels below only apply while this is on.")
            .translation(KEY + "sketchbook.require_bond").define("require_bond", true);
        String[] tiers = {"uncommon", "rare", "very_rare"};
        int[] defaults = {25, 50, 90};
        for (int i = 0; i < tiers.length; i++) {
            SKETCHBOOK_BOND[i] = b.comment("Bond (0 to 100) a dragon needs before the Sketchbook offers its " + tiers[i].replace('_', ' ')
                    + " colors and markings. Common ones are always offered. 0 unlocks the tier for everyone.")
                .translation(KEY + "sketchbook." + tiers[i]).defineInRange(tiers[i], defaults[i], 0, 100);
        }
        b.pop();
        b.translation(KEY + "stable_plate").push("stable_plate");
        STABLE_RADIUS = b.comment("How far, in blocks, a Stable Plate on a Dragon Roost holds the dragons assigned to that roost in their stay order.")
            .translation(KEY + "stable_plate.radius").defineInRange("radius", 24.0, 4.0, 128.0);
        b.pop();
        b.translation(KEY + "eels").push("eels");
        EEL_FEAR = b.comment("Wild dragons run from live eels and eel items. Tamed dragons only sniff and hiss at eel items and never run. Turn off to stop it.")
            .translation(KEY + "eels.fear").define("dragons_fear_eels", true);
        b.pop();
        b.translation(KEY + "grudges").push("grudges");
        GRUDGE_WARNINGS = b.comment("Tell an owner in chat when one of their tamed dragons is growing angry with them or afraid of them,",
                "for example after being hit by accident. Only the owner sees it, once until the dragon calms down. Turn off to stop it.")
            .translation(KEY + "grudges.warn").define("warn_owner", true);
        b.pop();
        b.comment("Stat rating per dragon species. DEFAULT keeps Book of Dragons' own stats. S, A, B, C or D makes that stat stronger or",
                "weaker for every dragon of the species, from S (best) to D (worst). The letters printed in the Book do not change:",
                "since Book of Dragons 1.4.3 they compare the species with each other.")
            .translation(KEY + "ratings").push("ratings");
        for (DragonType type : DragonType.values()) {
            String species = type.getSerializedName();
            if (NOT_YET_IN_GAME.contains(species)) continue;
            b.translation(KEY + "ratings." + species).push(species);
            Map<PrimaryAttribute, ModConfigSpec.EnumValue<Rating>> row = new EnumMap<>(PrimaryAttribute.class);
            for (PrimaryAttribute attribute : PrimaryAttribute.values()) {
                row.put(attribute, b.comment(attribute.getDisplayName())
                    .translation(KEY + "ratings." + species + "." + attribute.name()).defineEnum(attribute.name(), Rating.DEFAULT));
            }
            RATINGS.put(type, row);
            b.pop();
        }
        b.pop();
        SPEC = b.build();
    }

    /**
     * The server's ratings, as this client was told on joining: how far each stat that is not on DEFAULT is moved, by "species.STAT".
     * A rider's own game flies the dragon, so it must use the server's ratings and not those in the player's own file.
     */
    private static volatile Map<String, Integer> fromServer = Map.of();

    /** Server to client: the ratings in use. */
    public record Ratings(Map<String, Integer> shifts) implements CustomPacketPayload {
        public static final Type<Ratings> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(BodAddon.MOD_ID, "ratings"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Ratings> CODEC = ByteBufCodecs.<ByteBuf, String, Integer, Map<String, Integer>>map(
            HashMap::new, ByteBufCodecs.STRING_UTF8, ByteBufCodecs.VAR_INT).map(Ratings::new, Ratings::shifts).cast();
        @Override public Type<Ratings> type() { return TYPE; }
    }

    static Ratings ratings() {
        Map<String, Integer> shifts = new HashMap<>();
        RATINGS.forEach((type, row) -> row.keySet().forEach(attribute -> {
            int shift = shift(type, attribute);
            if (shift != 0) shifts.put(key(type, attribute), shift);
        }));
        return new Ratings(shifts);
    }

    public static void useServerRatings(Ratings ratings) {
        fromServer = Map.copyOf(ratings.shifts());
    }

    private static String key(DragonType type, PrimaryAttribute attribute) {
        return type.getSerializedName() + "." + attribute.name();
    }

    private static void send(ServerPlayer player) {
        if (player.connection != null && player.connection.hasChannel(Ratings.TYPE)) PacketDistributor.sendToPlayer(player, ratings());
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) Safeguard.run(Safeguard.Feature.RATINGS, () -> send(player));
    }

    /** How far a rating moves a dragon's gene score for this stat; 0 on DEFAULT. */
    private static int shift(DragonType type, PrimaryAttribute attribute) {
        if (!SPEC.isLoaded()) return 0;
        Rating rating = RATINGS.get(type).get(attribute).get();
        return rating == Rating.DEFAULT ? 0 : rating.middle - AVERAGE;
    }

    public static double shift(FaunaCreature dragon, PrimaryAttribute attribute) {
        DragonType type = ratedType(dragon);
        return type == null ? 0 : shift(dragon, type, attribute);
    }

    /** Read whenever the engine works out a dragon's stats. */
    private static double shift(FaunaCreature dragon, DragonType type, PrimaryAttribute attribute) {
        return dragon.level().isClientSide ? fromServer.getOrDefault(key(type, attribute), 0) : shift(type, attribute);
    }

    /** Null for a species without ratings, such as another add-on's: Book of Dragons calls any species it does not know a Night Fury. */
    private static DragonType ratedType(FaunaCreature dragon) {
        DragonType type = DragonType.of(dragon);
        return RATINGS.containsKey(type) && type.key().equals(Dragons.species(dragon)) ? type : null;
    }

    /** Hands the ratings to a dragon's body, which adds them each time it computes its stats. Once per body. */
    static void rate(FaunaCreature dragon) {
        DragonType type = ratedType(dragon);
        if (type == null || !RATED.add(dragon)) return;
        for (PrimaryAttribute attribute : PrimaryAttribute.values()) Stats.of(dragon).add(attribute, () -> shift(dragon, type, attribute));
        // The engine sets health when it works out stats, which would revive a dragon that was saved while dying.
        if (dragon.isAlive() && Arrays.stream(PrimaryAttribute.values()).anyMatch(attribute -> shift(dragon, type, attribute) != 0)) Dragons.refreshStats(dragon);
    }

    /** Recomputes the stats of every loaded dragon after a rating changed. The engine keeps each one's health fraction. */
    static void refreshDragons(MinecraftServer server) {
        server.getPlayerList().getPlayers().forEach(BodAddonConfig::send);
        for (ServerLevel level : server.getAllLevels()) {
            for (Entity e : level.getAllEntities()) {
                if (!(Dragons.of(e) instanceof FaunaCreature d) || !d.isAlive()) continue;   // the engine sets health, which would revive a dying one
                Dragons.refreshStats(d);
            }
        }
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (Dragons.of(event.getEntity()) instanceof FaunaCreature dragon) Safeguard.run(Safeguard.Feature.RATINGS, () -> rate(dragon));
    }

    /** The file was edited while the game runs (or the in-game screen saved it). */
    public static void onConfigReloaded(ModConfigEvent.Reloading event) {
        if (event.getConfig().getSpec() != SPEC) return;
        // This event comes from a file-watching thread; dragons belong to the server's.
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) server.execute(() -> Safeguard.run(Safeguard.Feature.RATINGS, () -> refreshDragons(server)));
    }

    private BodAddonConfig() {}
}
