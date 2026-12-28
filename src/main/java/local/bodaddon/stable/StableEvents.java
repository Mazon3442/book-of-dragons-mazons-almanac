package local.bodaddon.stable;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import local.bodaddon.BodAddonConfig;
import local.bodaddon.Safeguard;
import local.bodaddon.compat.BeyondTheBond;
import local.bodaddon.dragon.GrudgeWarnings;
import local.bodaddon.trough.FeedingTroughBlockEntity;
import net.magister.liberanimalium.chassis.component.simulation.FaunaNeedsSystem;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.level.block.entity.BlockEntity;
import local.bodaddon.dragon.Dragons;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.magister.liberanimalium.fauna.api.Order;
import net.magister.liberanimalium.fauna.core.FaunaMind;
import net.magister.liberanimalium.fauna.know.Obedience;
import net.magister.liberanimalium.roost.RoostBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * What the Stable Plate does. The engine lets a dragon refuse or drift away from a stay order according to its
 * compliance (a 0-1 value from bond and temper). While a tamed dragon is within range of a plated roost that value is pinned
 * to 1, so it obeys and keeps its order. That applies only to a dragon assigned to a roost (one of its occupants) that is under a stay
 * order. A roost counts once a Stable Sign linked to it stands within range. Once it is hurt the pin is lifted for a while, so it can fight or flee as it
 * normally would, then settles back.
 * <p>
 * Under a stay order the engine scales a dragon's urge to eat by (1 - compliance) and its urge to sleep by (1 - compliance / 2),
 * so a pinned dragon cannot feed and sleeps badly. A hungry dragon also starts to see people as prey once its hunger passes its
 * prey line (0.3 for the most aggressive). So the pin is only ever held on a fed, rested, awake dragon: it is let go completely,
 * back to the engine, well before either need matters, and only taken up again once the dragon has eaten and slept.
 */
public final class StableEvents {
    private static final String HURT_KEY = "bodaddon_stable_hurt";
    private static final String HELD_KEY = "bodaddon_stable_held";
    private static final String RESTING_KEY = "bodaddon_stable_resting";
    /** Hunger (0 to 1) at which a held dragon is let go to eat: below every species' prey line, so it never turns on people first. */
    public static final float HUNGER_LET_GO = 0.2F;
    /** Sleep need (0 to 1) at which a held dragon is let go to sleep; the Book shows "Exhausted" only at 0.75. */
    public static final float SLEEP_LET_GO = 0.3F;
    /** A dragon that was let go is held again only once both needs are down to this, and it is awake and not eating. */
    private static final float SETTLED = 0.1F;
    private static final int CHECK_PERIOD = 20;
    private static final int HURT_WINDOW = 30 * 20;

    @SubscribeEvent
    public static void onTick(EntityTickEvent.Post event) {
        if (!(Dragons.of(event.getEntity()) instanceof FaunaCreature dragon) || !(dragon.level() instanceof ServerLevel level)) return;
        boolean checkRoost = (dragon.tickCount + dragon.getId()) % CHECK_PERIOD == 0;
        if (!checkRoost && !dragon.getPersistentData().getBoolean(HELD_KEY)) return;
        // If the plate ever has to switch off, each dragon it was holding is handed back to the engine on its next check.
        Safeguard.run(Safeguard.Feature.STABLE_PLATE, () -> tick(level, dragon, checkRoost), () -> release(dragon));
    }

    private static void tick(ServerLevel level, FaunaCreature dragon, boolean checkRoost) {
        FaunaMind mind = Dragons.mind(dragon);
        if (mind == null) return;
        CompoundTag data = dragon.getPersistentData();
        boolean recentlyHurt = level.getGameTime() - data.getLong(HURT_KEY) <= HURT_WINDOW && data.contains(HURT_KEY);
        // Only a tamed dragon that lives at the roost and is under a stay order is held: one that has been called or told to
        // follow or roam is the owner's to command, whatever is nearby.
        boolean hold = dragon.isTame() && !recentlyHurt && Dragons.order(dragon) == Order.STAY
            && (!checkRoost || PlateData.get(level).holds(level, dragon, BodAddonConfig.STABLE_RADIUS.get()));
        if (hold) {
            float hunger = Dragons.hungerLevel(dragon);
            float sleep = mind.reservoirs().fatigue();
            boolean resting = !Float.isFinite(hunger) || !Float.isFinite(sleep) || Dragons.asleep(dragon) || Dragons.isEating(dragon)
                || (data.getBoolean(RESTING_KEY) ? hunger > SETTLED || sleep > SETTLED
                    : hunger >= HUNGER_LET_GO || sleep >= SLEEP_LET_GO);
            // Between roost scans only release an existing hold. Never acquire one without checking the link.
            if (!checkRoost && !resting) return;
            if (resting) data.putBoolean(RESTING_KEY, true);
            else data.remove(RESTING_KEY);
            pin(mind, data, !resting);
        } else {
            data.remove(RESTING_KEY);
            pin(mind, data, false);
        }
    }

    /** Whether the plate is holding this dragon now, or let it go only to eat or sleep. */
    public static boolean wasHeld(CompoundTag data) {
        return data.getBoolean(HELD_KEY) || data.getBoolean(RESTING_KEY);
    }

    private static void release(FaunaCreature dragon) {
        CompoundTag data = dragon.getPersistentData();
        if (!wasHeld(data)) return;
        if (Dragons.mind(dragon) == null) return;
        pin(Dragons.mind(dragon), data, false);
        data.remove(RESTING_KEY);
    }

    /** Pins compliance at 1, or hands it back to the engine if this class pinned it. */
    private static void pin(FaunaMind mind, CompoundTag data, boolean on) {
        boolean held = data.getBoolean(HELD_KEY);
        if (!on && !held) return;
        Obedience obedience = mind.knowledge().obedience();
        if (FORCED == null) throw new IllegalStateException("FAUNA Engine no longer has Obedience.forced");
        try {
            float forced = FORCED.getFloat(obedience);
            // A different override belongs to someone else. A resting dragon owns no override at all.
            if (held && forced == 1.0F) {
                if (on) return;
                FORCED.setFloat(obedience, Float.NaN);
            } else if (on && Float.isNaN(forced) && Float.isFinite(obedience.compliance())) {
                mind.forceComply(1.0F);
                data.putBoolean(HELD_KEY, true);
                return;
            }
            data.remove(HELD_KEY);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The engine's override for compliance. Clear only this field: forceComply(NaN) also poisons live owner opinions. */
    private static final Field FORCED;
    static {
        Field field;
        try {
            field = Obedience.class.getDeclaredField("forced");
            if (field.getType() != float.class || !field.trySetAccessible()) field = null;
        } catch (ReflectiveOperationException e) {
            field = null;
        }
        FORCED = field;
    }

    /** What sneak-right-click on a Stable Sign shows: the link, and how the tamed dragons around the roost are being held. */
    public static List<Component> status(ServerLevel level, BlockPos signPos, String stableName) {
        List<Component> lines = new ArrayList<>();
        lines.add(stableName.isEmpty() ? Component.translatable("bodaddon.stable.status.unnamed")
            : Component.translatable("bodaddon.stable.status.name", stableName));
        BlockPos roost = PlateData.get(level).roostOf(signPos);
        if (roost == null) {
            lines.add(Component.translatable("bodaddon.stable.status.unlinked"));
            return lines;
        }
        double radius = BodAddonConfig.STABLE_RADIUS.get();
        if (level.isLoaded(roost) && !(level.getBlockState(roost).getBlock() instanceof RoostBlock)) {
            lines.add(Component.translatable("bodaddon.stable.status.missing"));
            return lines;
        }
        lines.add(Component.translatable("bodaddon.stable.status.roost", roost.getX(), roost.getY(), roost.getZ(),
            Math.round(Math.sqrt(signPos.distSqr(roost))), Math.round(radius)));
        if (signPos.getCenter().distanceToSqr(roost.getCenter()) > radius * radius) {
            lines.add(Component.translatable("bodaddon.stable.status.far"));
            return lines;
        }
        PlateData plates = PlateData.get(level);
        int listed = 0;
        for (FaunaCreature dragon : Dragons.in(level, new AABB(roost).inflate(radius))) {
            if (!dragon.isTame() || !plates.holds(level, dragon, radius)) continue;
            CompoundTag data = dragon.getPersistentData();
            boolean hurt = data.contains(HURT_KEY) && level.getGameTime() - data.getLong(HURT_KEY) <= HURT_WINDOW;
            String key = hurt ? "hurt" : data.getBoolean(RESTING_KEY) ? "resting" : "held";
            lines.add(rosterLine(dragon, key));
            Component comfort = comfortLine(dragon);
            if (comfort != null) lines.add(comfort);
            listed++;
        }
        if (listed == 0) lines.add(Component.translatable("bodaddon.stable.status.none", Math.round(radius)));
        List<FeedingTroughBlockEntity> troughs = troughs(level, roost, radius);
        for (FeedingTroughBlockEntity trough : troughs) {
            BlockPos at = trough.getBlockPos();
            lines.add(Component.translatable("bodaddon.stable.status.trough", at.getX(), at.getY(), at.getZ(), trough.storedCount()));
        }
        if (troughs.isEmpty()) lines.add(Component.translatable("bodaddon.stable.status.no_trough"));
        return lines;
    }

    /** One dragon: how the stable is holding it, its food and health, whether it is asleep or tired, and any grudge. */
    private static MutableComponent rosterLine(FaunaCreature dragon, String key) {
        MutableComponent line = Component.translatable("bodaddon.stable.status.dragon." + key, dragon.getDisplayName());
        FaunaNeedsSystem needs = Dragons.needs(dragon);
        if (needs != null) line.append(Component.translatable("bodaddon.stable.roster.food", Math.round(needs.getFoodLevel())));
        line.append(Component.translatable("bodaddon.stable.roster.health",
            Math.round(100 * dragon.getHealth() / Math.max(1.0F, dragon.getMaxHealth()))));
        FaunaMind mind = Dragons.mind(dragon);
        if (Dragons.asleep(dragon)) line.append(Component.translatable("bodaddon.stable.roster.asleep"));
        else if (mind != null && mind.reservoirs().fatigue() >= SLEEP_LET_GO) line.append(Component.translatable("bodaddon.stable.roster.tired"));
        String grudge = Safeguard.call(Safeguard.Feature.GRUDGE_WARNINGS, () -> GrudgeWarnings.feeling(dragon), null);
        if (grudge != null) line.append(Component.translatable("bodaddon.stable.roster." + grudge).withStyle(ChatFormatting.GOLD));
        return line;
    }

    /**
     * With Beyond the Bond, a line for a dragon that dislikes the climate or weather where it stays, and what may help. Beyond
     * the Bond never moves a dragon that is told to stay, so a stable dragon cannot leave to find a better spot by itself.
     */
    private static Component comfortLine(FaunaCreature dragon) {
        BeyondTheBond.Comfort comfort = BeyondTheBond.comfort(dragon);
        if (comfort == null) return null;
        Component name = dragon.getDisplayName();
        if (comfort.climateRating() < 0) {
            String climate = comfort.climate();
            String key = climate.contains("hot") ? "too_hot" : climate.contains("cold") ? "too_cold" : "climate";
            return Component.translatable("bodaddon.stable.comfort." + key, name, tasteName(climate)).withStyle(ChatFormatting.YELLOW);
        }
        if (comfort.weatherRating() < 0) {
            String key = "clear".equals(comfort.weather()) ? "weather_clear" : "weather";
            return Component.translatable("bodaddon.stable.comfort." + key, name, tasteName(comfort.weather())).withStyle(ChatFormatting.YELLOW);
        }
        return null;
    }

    /** Beyond the Bond's own name for a climate or weather, as its book shows it. */
    private static Component tasteName(String value) {
        return Component.translatableWithFallback("beyondthebond.book.value." + value, value.replace('_', ' '));
    }

    /** The loaded Feeding Troughs linked to the stable around {@code roost}. */
    private static List<FeedingTroughBlockEntity> troughs(ServerLevel level, BlockPos roost, double radius) {
        List<FeedingTroughBlockEntity> out = new ArrayList<>();
        int reach = (int) Math.ceil(radius);
        for (int cx = (roost.getX() - reach) >> 4; cx <= (roost.getX() + reach) >> 4; cx++) {
            for (int cz = (roost.getZ() - reach) >> 4; cz <= (roost.getZ() + reach) >> 4; cz++) {
                if (!level.hasChunk(cx, cz)) continue;
                for (BlockEntity entity : level.getChunk(cx, cz).getBlockEntities().values()) {
                    if (entity instanceof FeedingTroughBlockEntity trough && roost.equals(trough.stableRoost())) out.add(trough);
                }
            }
        }
        return out;
    }

    @SubscribeEvent
    public static void onDamaged(LivingDamageEvent.Post event) {
        if (Dragons.of(event.getEntity()) instanceof FaunaCreature dragon && !dragon.level().isClientSide && event.getNewDamage() > 0) {
            Safeguard.run(Safeguard.Feature.STABLE_PLATE,
                () -> dragon.getPersistentData().putLong(HURT_KEY, dragon.level().getGameTime()));
        }
    }

    /** Forget signs that have been broken, and signs whose roost has been broken. */
    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.getGameTime() % 200 != 0) return;
        Safeguard.run(Safeguard.Feature.STABLE_PLATE, () -> forgetBrokenSigns(level));
    }

    private static void forgetBrokenSigns(ServerLevel level) {
        PlateData data = PlateData.get(level);
        for (BlockPos[] pair : data.pairs()) {
            boolean signGone = level.isLoaded(pair[0]) && !(level.getBlockState(pair[0]).getBlock() instanceof StableSignBlock);
            boolean roostGone = level.isLoaded(pair[1]) && !(level.getBlockState(pair[1]).getBlock() instanceof RoostBlock);
            if (signGone || roostGone) data.removeSign(pair[0]);
        }
    }

    private StableEvents() {}
}
