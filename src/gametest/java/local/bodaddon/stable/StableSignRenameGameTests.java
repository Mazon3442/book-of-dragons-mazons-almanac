package local.bodaddon.stable;

import java.util.UUID;

import com.mojang.authlib.GameProfile;
import local.bodaddon.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The Stable Sign's rename message can be forged: only a player in reach who may build can rename, and names are cleaned. */
@GameTestHolder("bodaddon")
@PrefixGameTestTemplate(false)
public final class StableSignRenameGameTests {
    @GameTest(template = "empty")
    public static void renamesNeedReachAndBuildRightsAndAreCleaned(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(2, 2, 2));
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(pos, ModBlocks.STABLE_SIGN.get().defaultBlockState()
            .setValue(StableSignBlock.MOUNT, StableSignBlock.Mount.FLOOR), 3);
        StableSignBlockEntity sign = (StableSignBlockEntity) level.getBlockEntity(pos);
        ServerPlayer player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "SignTest"),
            ClientInformation.createDefault());
        player.setPos(pos.getCenter().add(1, 0, 0));
        // Changing game mode sends packets, so give the test player a connection that drops them.
        player.connection = new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), player,
            CommonListenerCookie.createInitial(player.getGameProfile(), false)) {
            @Override public void send(Packet<?> packet) {}
        };

        helper.assertTrue(StablePayloads.rename(player, pos, "Home"), "A survival player in reach can rename");
        helper.assertTrue(sign.name().equals("Home"), "The name is stored: " + sign.name());

        helper.assertTrue(StablePayloads.rename(player, pos, "  §cRed\n\u0000Roost That Is Far Too Long  "), "Messy names are accepted");
        helper.assertTrue(!sign.name().contains("§") && !sign.name().contains("\n") && !sign.name().contains("\u0000")
            && sign.name().length() <= StableSignBlockEntity.MAX_NAME, "Formatting codes and control characters are removed: " + sign.name());
        String kept = sign.name();

        player.setGameMode(GameType.ADVENTURE);
        helper.assertTrue(!StablePayloads.rename(player, pos, "Taken"), "An adventure-mode visitor cannot rename");
        player.setGameMode(GameType.SPECTATOR);
        helper.assertTrue(!StablePayloads.rename(player, pos, "Taken"), "A spectator cannot rename");
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(pos.getCenter().add(30, 0, 0));
        helper.assertTrue(!StablePayloads.rename(player, pos, "Taken"), "A player out of reach cannot rename");
        player.setPos(pos.getCenter().add(1, 0, 0));
        helper.assertTrue(!StablePayloads.rename(player, pos.above(5), "Taken"), "A block that is not a Stable Sign cannot be renamed");
        helper.assertTrue(sign.name().equals(kept), "Refused renames leave the name alone: " + sign.name());
        helper.succeed();
    }
}
