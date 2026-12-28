package local.bodaddon.dragon;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.mojang.authlib.GameProfile;
import net.magister.bookofdragons.entity.ModEntities;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Owners hear once when a tamed dragon of theirs grows angry with them or afraid of them, and are not nagged. */
@GameTestHolder("bodaddon")
@PrefixGameTestTemplate(false)
public final class GrudgeWarningsGameTests {

    /** One warning when anger crosses the line; none while it stays high; another only after calming and the cooldown. */
    @GameTest(template = "empty")
    public static void warnsOnceAndAgainOnlyAfterCalmingDown(GameTestHelper helper) {
        List<String> said = new ArrayList<>();
        ServerPlayer owner = owner(helper, said);
        FaunaCreature dragon = tamed(helper, owner.getUUID());

        feel(dragon, owner.getUUID(), 0.3F, 0.0F);
        check(helper, dragon, owner);
        helper.assertTrue(said.isEmpty(), "A little anger is not worth a warning: " + said);

        feel(dragon, owner.getUUID(), 0.6F, 0.0F);
        check(helper, dragon, owner);
        helper.assertTrue(said.equals(List.of("bodaddon.grudge.angry")), "Growing anger warns the owner once: " + said + " " + feelings(dragon, owner));
        check(helper, dragon, owner);
        helper.assertTrue(said.size() == 1, "Still angry is not a new warning: " + said);

        feel(dragon, owner.getUUID(), 0.1F, 0.0F);
        check(helper, dragon, owner);
        feel(dragon, owner.getUUID(), 0.6F, 0.0F);
        check(helper, dragon, owner);
        helper.assertTrue(said.size() == 1, "Calming and souring again right away waits out the cooldown: " + said);

        dragon.getPersistentData().putLong(GrudgeWarnings.WARNED_AT_KEY, helper.getLevel().getGameTime() - GrudgeWarnings.COOLDOWN_TICKS);
        check(helper, dragon, owner);
        helper.assertTrue(said.size() == 2, "After calming down and the cooldown, a new grudge warns again: " + said);
        helper.succeed();
    }

    /** Fear gets its own message, and an owner who was offline is told once they are back. */
    @GameTest(template = "empty")
    public static void fearIsNamedAndOfflineOwnersAreToldLater(GameTestHelper helper) {
        List<String> said = new ArrayList<>();
        ServerPlayer owner = owner(helper, said);
        FaunaCreature dragon = tamed(helper, owner.getUUID());
        feel(dragon, owner.getUUID(), 0.1F, 0.7F);

        GrudgeWarnings.check(helper.getLevel(), dragon, owner.getUUID(), null);
        helper.assertFalse(dragon.getPersistentData().getBoolean(GrudgeWarnings.WARNED_KEY), "Nobody was told, so nothing is marked");
        check(helper, dragon, owner);
        helper.assertTrue(said.equals(List.of("bodaddon.grudge.afraid")), "The returning owner hears the dragon is afraid: " + said + " " + feelings(dragon, owner));
        helper.succeed();
    }

    /** The warning only reports: it leaves the dragon's feelings and taming exactly as they were. */
    @GameTest(template = "empty")
    public static void warningChangesNothingAboutTheDragon(GameTestHelper helper) {
        List<String> said = new ArrayList<>();
        ServerPlayer owner = owner(helper, said);
        FaunaCreature dragon = tamed(helper, owner.getUUID());
        feel(dragon, owner.getUUID(), 0.8F, 0.5F);
        var before = Dragons.mind(dragon).knowledge().social().remembered(owner.getUUID());

        check(helper, dragon, owner);
        var after = Dragons.mind(dragon).knowledge().social().remembered(owner.getUUID());
        helper.assertTrue(said.size() == 1, "The owner was warned: " + said + " " + feelings(dragon, owner));
        helper.assertTrue(before.anger() == after.anger() && before.fear() == after.fear() && before.like() == after.like(),
            "Feelings are untouched: " + before + " -> " + after);
        helper.assertTrue(dragon.isTame() && owner.getUUID().equals(Dragons.ownerId(dragon)), "Still tamed by its owner");
        helper.succeed();
    }

    private static FaunaCreature tamed(GameTestHelper helper, UUID owner) {
        FaunaCreature dragon = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 2, 2, 2);
        Dragons.adopt(dragon, owner);
        return dragon;
    }

    /** Sets anger and fear toward {@code who}, keeping the taming flag as it is. */
    private static void feel(FaunaCreature dragon, UUID who, float anger, float fear) {
        var social = Dragons.mind(dragon).knowledge().social();
        social.angerTo(who, anger, social.remembered(who).ritual());
        social.fearTo(who, fear);
    }

    private static String feelings(FaunaCreature dragon, ServerPlayer owner) {
        return Dragons.mind(dragon).knowledge().social().remembered(owner.getUUID()) + " " + dragon.getPersistentData();
    }

    private static void check(GameTestHelper helper, FaunaCreature dragon, ServerPlayer owner) {
        GrudgeWarnings.check(helper.getLevel(), dragon, owner.getUUID(), owner);
    }

    /** A player whose chat lines (as translation keys) land in {@code said}. */
    private static ServerPlayer owner(GameTestHelper helper, List<String> said) {
        var level = helper.getLevel();
        ServerPlayer player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "GrudgeTest"),
            ClientInformation.createDefault());
        var cookie = CommonListenerCookie.createInitial(player.getGameProfile(), false);
        player.connection = new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), player, cookie) {
            @Override
            public void send(Packet<?> packet) { hear(packet); }

            @Override
            public void send(Packet<?> packet, PacketSendListener listener) { hear(packet); }

            private void hear(Packet<?> packet) {
                if (packet instanceof ClientboundSystemChatPacket chat && chat.content().getContents() instanceof TranslatableContents t) {
                    said.add(t.getKey());
                }
            }
        };
        return player;
    }
}
