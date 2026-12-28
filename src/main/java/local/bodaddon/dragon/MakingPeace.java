package local.bodaddon.dragon;

import java.util.UUID;

import local.bodaddon.BodAddonConfig;
import local.bodaddon.Safeguard;
import local.bodaddon.stable.PlateData;
import local.bodaddon.stable.StableEvents;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Eases a tamed dragon's anger and fear toward its owner.
 *
 * <p>Before 0.4.3 the Stable Plate could leave roost dragons hungry and short of sleep until they turned on everyone, owner
 * included, and before 0.4.1 Sagefruit could make a tamed dragon side with a wild one its owner was fighting. FAUNA Engine 1.3
 * keeps grudges in long-term memory, so those dragons could stay hostile to their owner long after the cause was fixed. Every
 * tamed dragon those features touched gets one amnesty toward its owner, and a Dragon Treat eases a grudge a little each time.
 *
 * <p>This goes through the engine's {@code soothe}, which reads the dragon's long-term memory and keeps the taming ritual flag.
 * Setting anger directly would not: the owner may only be in long-term memory, and writing that row back with the ritual flag
 * cleared would untame the dragon.
 */
public final class MakingPeace {
    private static final String DONE_KEY = "bodaddon_peace_v1";
    private static final String FRIENDS_KEY = "bodaddon_friends";
    private static final int CHECK_PERIOD = 20;

    /**
     * Lowers the dragon's anger and fear toward {@code who} by up to {@code amount} (0 to 1). Returns whether there was any
     * to ease.
     */
    public static boolean soothe(FaunaCreature dragon, UUID who, float amount) {
        var mind = Dragons.mind(dragon);
        if (mind == null || who == null || amount <= 0) return false;
        var social = mind.knowledge().social();
        var opinion = social.remembered(who);
        float grudge = Math.max(opinion.anger(), opinion.fear());
        // A NaN grudge (see MindRepair) would turn into more NaN here; leave it to be mended.
        if (!(grudge > 0)) return false;
        // soothe() past zero tips over into calm, so ease by no more than the larger of the two.
        social.soothe(who, Math.min(amount, grudge));
        if (dragon.getTarget() instanceof LivingEntity target && who.equals(target.getUUID())) dragon.setTarget(null);
        if (dragon.getLastHurtByMob() != null && who.equals(dragon.getLastHurtByMob().getUUID())) dragon.setLastHurtByMob(null);
        if (who.equals(mind.engagedId()) && mind.engagement() != null) mind.engagement().reset(mind.handle());
        return true;
    }

    /** Whether one of the features that once turned dragons against their owners has touched this dragon. */
    static boolean touchedByOldBugs(ServerLevel level, FaunaCreature dragon) {
        CompoundTag data = dragon.getPersistentData();
        return data.contains(FRIENDS_KEY) || StableEvents.wasHeld(data)
            || PlateData.get(level).holds(level, dragon, BodAddonConfig.STABLE_RADIUS.get());
    }

    @SubscribeEvent
    public static void onTick(EntityTickEvent.Post event) {
        if (!(Dragons.of(event.getEntity()) instanceof FaunaCreature dragon) || !(dragon.level() instanceof ServerLevel level)) return;
        if ((dragon.tickCount + dragon.getId()) % CHECK_PERIOD != 0) return;
        CompoundTag data = dragon.getPersistentData();
        if (data.getBoolean(DONE_KEY)) return;
        Safeguard.run(Safeguard.Feature.MAKING_PEACE, () -> {
            if (!dragon.isTame() || Dragons.ownerId(dragon) == null) return;
            if (touchedByOldBugs(level, dragon)) soothe(dragon, Dragons.ownerId(dragon), 1.0F);
            data.putBoolean(DONE_KEY, true);
        });
    }

    private MakingPeace() {}
}
