package local.bodaddon.item;

import local.bodaddon.dragon.MakingPeace;
import local.bodaddon.dragon.Dragons;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;

public final class DragonTreatItem extends DragonCareItem {
    // Bond uses 0..1000 internally: 15 points is 1.5 on the player's 0..100 scale.
    static final int BOND_PER_TREAT = 15;
    static final int MAX_BOND = 1000;

    public DragonTreatItem(Properties properties) {
        super(properties);
    }

    /** How much of a grudge (anger or fear, 0 to 1) toward the owner one treat eases: four treats clear the worst. */
    static final float SOOTHE_PER_TREAT = 0.25F;

    @Override
    protected boolean apply(ServerLevel level, Player player, FaunaCreature dragon) {
        if (Dragons.mind(dragon) == null) return false;
        int bond = Dragons.bond(dragon, player.getUUID());
        boolean soothed = MakingPeace.soothe(dragon, player.getUUID(), SOOTHE_PER_TREAT);
        if (bond >= MAX_BOND && !soothed) {
            player.displayClientMessage(Component.translatable("bodaddon.care.bond_full"), true);
            return false;
        }
        if (soothed) player.displayClientMessage(Component.translatable("bodaddon.care.soothed"), true);
        if (bond < MAX_BOND) Dragons.setBond(dragon, player.getUUID(), Math.min(MAX_BOND, Math.max(0, bond) + BOND_PER_TREAT));
        level.sendParticles(ParticleTypes.HEART, dragon.getX(), dragon.getEyeY(), dragon.getZ(), 5, 0.4, 0.2, 0.4, 0.02);
        level.playSound(null, dragon.blockPosition(), SoundEvents.GENERIC_EAT, SoundSource.NEUTRAL, 0.6F, 1.0F);
        return true;
    }
}
