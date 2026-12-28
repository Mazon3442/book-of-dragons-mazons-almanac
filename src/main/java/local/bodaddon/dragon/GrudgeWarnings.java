package local.bodaddon.dragon;

import java.util.UUID;

import local.bodaddon.BodAddonConfig;
import local.bodaddon.Safeguard;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Tells an owner when one of their tamed dragons is turning against them.
 *
 * <p>FAUNA Engine 1.3 makes a dragon angry at whoever hits it (a sweeping sword or a stray arrow counts) or hurts its packmates,
 * afraid of whoever startles or crowds it, and keeps those grudges in long-term memory. The Book of Dragons shows them on the
 * dragon's page, but only to a player who thinks to look, so a dragon could sour for days and then turn on its owner without
 * warning. This changes nothing about how the dragon feels: it only says so, once, in chat.
 *
 * <p>The owner is warned when anger or fear toward them reaches {@link #WARN_AT}, and not again until it has fallen below
 * {@link #CALM_AT} and risen again, and never twice within {@link #COOLDOWN_TICKS}. Both are kept on the dragon, so relogging or a
 * restart doesn't repeat a warning.
 */
public final class GrudgeWarnings {
    /** Anger or fear (0 to 1) at which the owner is warned. Two Dragon Treats bring it back below {@link #CALM_AT}. */
    public static final float WARN_AT = 0.4F;
    static final float CALM_AT = 0.2F;
    static final long COOLDOWN_TICKS = 20 * 60 * 5;
    static final int CHECK_PERIOD = 100;
    static final String WARNED_KEY = "bodaddon_grudge_warned";
    static final String WARNED_AT_KEY = "bodaddon_grudge_warned_at";

    @SubscribeEvent
    public static void onTick(EntityTickEvent.Post event) {
        if (!(Dragons.of(event.getEntity()) instanceof FaunaCreature dragon) || !(dragon.level() instanceof ServerLevel level)) return;
        if ((dragon.tickCount + dragon.getId()) % CHECK_PERIOD != 0 || !dragon.isTame()) return;
        if (!BodAddonConfig.GRUDGE_WARNINGS.get()) return;
        Safeguard.run(Safeguard.Feature.GRUDGE_WARNINGS, () -> {
            UUID owner = Dragons.ownerId(dragon);
            if (owner != null) check(level, dragon, owner, level.getServer().getPlayerList().getPlayer(owner));
        });
    }

    /** "angry" or "afraid" when this tamed dragon's grudge toward its owner is at the warning level, else null. */
    public static String feeling(FaunaCreature dragon) {
        UUID owner = Dragons.ownerId(dragon);
        var mind = Dragons.mind(dragon);
        if (owner == null || mind == null) return null;
        var opinion = mind.knowledge().social().remembered(owner);
        if (Math.max(opinion.anger(), opinion.fear()) < WARN_AT) return null;
        return opinion.anger() >= opinion.fear() ? "angry" : "afraid";
    }

    /** {@code player} is the owner if they are online, else null: the warning then waits until they are. */
    static void check(ServerLevel level, FaunaCreature dragon, UUID owner, ServerPlayer player) {
        var mind = Dragons.mind(dragon);
        if (mind == null) return;
        var opinion = mind.knowledge().social().remembered(owner);
        float grudge = Math.max(opinion.anger(), opinion.fear());
        CompoundTag data = dragon.getPersistentData();
        if (grudge < CALM_AT) {
            data.remove(WARNED_KEY);
            return;
        }
        if (grudge < WARN_AT || data.getBoolean(WARNED_KEY)) return;
        long now = level.getGameTime();
        if (data.contains(WARNED_AT_KEY) && now - data.getLong(WARNED_AT_KEY) < COOLDOWN_TICKS) return;
        if (player == null) return;
        String key = opinion.anger() >= opinion.fear() ? "bodaddon.grudge.angry" : "bodaddon.grudge.afraid";
        player.sendSystemMessage(Component.translatable(key, dragon.getDisplayName()).withStyle(ChatFormatting.GOLD));
        data.putBoolean(WARNED_KEY, true);
        data.putLong(WARNED_AT_KEY, now);
    }

    private GrudgeWarnings() {}
}
