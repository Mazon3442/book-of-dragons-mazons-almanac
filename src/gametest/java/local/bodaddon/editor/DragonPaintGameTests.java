package local.bodaddon.editor;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.zip.DeflaterOutputStream;

import com.mojang.authlib.GameProfile;
import net.magister.bookofdragons.entity.ModEntities;
import net.magister.bookofdragons.entity.base.dragon.DragonBase;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Advanced Paint on the server. A modified client can send any paint it likes, so only a whole, valid layer from a creative player
 * in reach may change a dragon. What is painted must still be there, for every player, after the world is saved and loaded.
 */
@GameTestHolder("bodaddon")
@PrefixGameTestTemplate(false)
public final class DragonPaintGameTests {
    private static final String KEY = "bodaddon_paint";
    private static final int PART = 28_000;
    private static final int MAX_PIXELS = 512 * 512;
    private static final int RED = 0xff0000ff, BLUE = 0xffff0000;

    @GameTest(template = "empty")
    public static void creativePlayerInReachCanPaintAndClear(GameTestHelper helper) {
        DragonBase dragon = SketchbookGameTests.dragon(helper);
        ServerPlayer creative = creative(helper, dragon);
        int[] small = pixels(64, RED);
        upload(creative, dragon, DragonPaint.encode(small));
        assertPaint(helper, dragon, small, "A creative player in reach can paint");

        // Random colors barely compress, so this is the largest upload the painter can make, and it takes many messages.
        int[] largest = new Random(1).ints(MAX_PIXELS).map(p -> p | 0xff000000).toArray();
        byte[] data = DragonPaint.encode(largest);
        helper.assertTrue(data.length > PART * 30, "The test needs paint that is split over many messages, not " + data.length + " bytes");
        upload(creative, dragon, data);
        assertPaint(helper, dragon, largest, "The largest skin arrives whole");

        upload(creative, dragon, DragonPaint.encode(new int[64 * 64]));
        helper.assertTrue(!dragon.getPersistentData().contains(KEY), "Sending empty paint gives the dragon its own skin back");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void brokenPaintIsRefused(GameTestHelper helper) {
        DragonBase dragon = SketchbookGameTests.dragon(helper);
        ServerPlayer creative = creative(helper, dragon);
        int[] original = pixels(64, RED);
        upload(creative, dragon, DragonPaint.encode(original));
        assertPaint(helper, dragon, original, "The dragon starts out painted");

        byte[] valid = DragonPaint.encode(pixels(64, BLUE));
        Map<String, byte[]> broken = new LinkedHashMap<>();
        broken.put("not compressed", new byte[] {1, 2, 3, 4, 5, 6, 7, 8});
        broken.put("cut short", Arrays.copyOf(valid, valid.length / 2));
        broken.put("no size", layer());
        broken.put("a size of zero", layer(0));
        broken.put("a negative size", layer(-1, BLUE));
        broken.put("the largest possible size", layer(Integer.MAX_VALUE, BLUE));
        int[] oversized = new int[MAX_PIXELS + 2];
        Arrays.fill(oversized, BLUE);
        oversized[0] = MAX_PIXELS + 1;
        broken.put("one pixel more than the largest skin", layer(oversized));
        broken.put("fewer pixels than its size", layer(4, BLUE, BLUE));
        broken.put("more pixels than its size", layer(1, BLUE, BLUE));
        broken.put("a see-through pixel", layer(2, BLUE, 0x80ff0000));
        broken.put("a color with no alpha", layer(2, BLUE, 0x00ff0000));
        broken.forEach((what, data) -> {
            upload(creative, dragon, data);
            assertPaint(helper, dragon, original, "Paint with " + what + " must be refused");
        });

        int[] repainted = pixels(64, BLUE);
        upload(creative, dragon, valid);
        assertPaint(helper, dragon, repainted, "Good paint is still accepted after broken paint");
        helper.succeed();
    }

    /** Messages that are missing, out of order, for two dragons at once, or that never stop. */
    @GameTest(template = "empty")
    public static void brokenUploadsAreRefused(GameTestHelper helper) {
        DragonBase dragon = SketchbookGameTests.dragon(helper);
        DragonBase other = SketchbookGameTests.dragon(helper);
        ServerPlayer creative = creative(helper, dragon);
        byte[] data = DragonPaint.encode(pixels(64, BLUE));
        int half = data.length / 2;
        byte[] first = Arrays.copyOf(data, half), second = Arrays.copyOfRange(data, half, data.length);

        for (int offset : new int[] {half, -1, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
            send(creative, dragon, offset, true, data);
            assertUnpainted(helper, dragon, "An upload must not start at " + offset);
        }
        for (int offset : new int[] {half - 1, half + 1, -1, Integer.MAX_VALUE}) {
            send(creative, dragon, 0, false, first);
            send(creative, dragon, offset, true, second);
            assertUnpainted(helper, dragon, "A second message at " + offset + " instead of " + half + " must be refused");
            send(creative, dragon, half, true, second);
            assertUnpainted(helper, dragon, "An upload that went wrong at " + offset + " must not carry on");
        }

        send(creative, dragon, 0, false, first);
        send(creative, other, half, true, second);
        assertUnpainted(helper, dragon, "An upload must not finish on another dragon");
        assertUnpainted(helper, other, "Another dragon must not receive half an upload");

        ServerPlayer helperPlayer = creative(helper, dragon);
        send(creative, dragon, 0, false, first);
        send(helperPlayer, dragon, half, true, second);
        assertUnpainted(helper, dragon, "A player must not finish another player's upload");
        send(creative, dragon, half, true, second);
        assertPaint(helper, dragon, pixels(64, BLUE), "The first player's upload is unharmed");
        dragon.getPersistentData().remove(KEY);

        // Valid paint followed by filler, well past the largest skin.
        byte[] endless = Arrays.copyOf(data, MAX_PIXELS * 4 + PART * 2);
        upload(creative, dragon, endless);
        assertUnpainted(helper, dragon, "An upload larger than the largest skin must be refused");

        send(creative, dragon, 0, false, first);
        upload(creative, dragon, data);
        assertPaint(helper, dragon, pixels(64, BLUE), "Starting again replaces an unfinished upload");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void onlyCreativePlayersInReachCanPaint(GameTestHelper helper) {
        DragonBase dragon = SketchbookGameTests.dragon(helper);
        int[] original = pixels(64, RED);
        ServerPlayer creative = creative(helper, dragon);
        upload(creative, dragon, DragonPaint.encode(original));
        byte[] paint = DragonPaint.encode(pixels(64, BLUE)), clear = new byte[0];

        // Owning the dragon does not help: painting belongs to the creative editor.
        ServerPlayer survival = SketchbookGameTests.player(helper, dragon);
        SketchbookGameTests.capturePackets(survival, new ArrayList<>());
        dragon.adopt(survival.getUUID());
        for (byte[] data : new byte[][] {paint, clear}) {
            upload(survival, dragon, data);
            assertPaint(helper, dragon, original, "A survival player must not paint or clear a dragon, even their own");
        }

        double reach = Math.sqrt(DragonEdits.REACH_SQ);
        creative.setPos(dragon.position().add(reach + 1, 0, 0));
        for (byte[] data : new byte[][] {paint, clear}) {
            upload(creative, dragon, data);
            assertPaint(helper, dragon, original, "A dragon out of reach must not be painted or cleared");
        }

        creative.setPos(dragon.position());
        send(creative, dragon, 0, false, Arrays.copyOf(paint, 10));
        creative.setPos(dragon.position().add(reach + 1, 0, 0));
        send(creative, dragon, 10, true, Arrays.copyOfRange(paint, 10, paint.length));
        assertPaint(helper, dragon, original, "Leaving reach halfway must stop the upload");

        creative.setPos(dragon.position());
        for (UUID target : new UUID[] {creative.getUUID(), UUID.randomUUID()}) {
            DragonPaint.receive(creative, new DragonPaint.Chunk(target, 0, true, paint));
        }
        helper.assertTrue(!creative.getPersistentData().contains(KEY), "Only dragons can be painted");

        creative.setPos(dragon.position().add(reach - 1, 0, 0));
        upload(creative, dragon, paint);
        assertPaint(helper, dragon, pixels(64, BLUE), "A creative player just inside reach can paint");
        helper.succeed();
    }

    /**
     * What a world save does to a dragon: it is written to bytes, dropped, and later read into a fresh entity. Whoever comes near
     * after that must be sent the same paint, and a dragon whose paint was cleared must stay clear.
     */
    @GameTest(template = "empty")
    public static void paintSurvivesAWorldReload(GameTestHelper helper) {
        DragonBase dragon = SketchbookGameTests.dragon(helper);
        ServerPlayer creative = creative(helper, dragon);
        int[] paint = new Random(2).ints(MAX_PIXELS).map(p -> p | 0xff000000).toArray();
        for (int i = 0; i < paint.length; i += 3) paint[i] = 0;   // unpainted pixels must stay unpainted
        upload(creative, dragon, DragonPaint.encode(paint));
        assertPaint(helper, dragon, paint, "The dragon starts out painted");

        DragonBase loaded = reload(helper, dragon);
        assertPaint(helper, loaded, paint, "Paint must survive saving and loading");
        List<DragonPaint.Layer> layers = layersSentWhenSeen(helper, loaded);
        helper.assertTrue(layers.size() == 1 && layers.get(0).dragon().equals(loaded.getUUID()),
            "A player who comes near a loaded dragon is sent its paint once, not " + layers.size() + " times");
        helper.assertTrue(Arrays.equals(decode(layers.get(0).data()), paint), "The paint sent after loading is the paint that was saved");

        upload(creative, loaded, new byte[0]);
        DragonBase cleared = reload(helper, loaded);
        assertUnpainted(helper, cleared, "Cleared paint must not come back after loading");
        helper.assertTrue(layersSentWhenSeen(helper, cleared).isEmpty(), "Nothing is sent for a dragon without paint");
        helper.succeed();
    }

    /** Saves the dragon to bytes as a region file does, removes it, and puts what was saved back in the world. */
    private static DragonBase reload(GameTestHelper helper, DragonBase dragon) {
        CompoundTag saved;
        try {
            var bytes = new ByteArrayOutputStream();
            NbtIo.writeCompressed(dragon.saveWithoutId(new CompoundTag()), bytes);
            saved = NbtIo.readCompressed(new ByteArrayInputStream(bytes.toByteArray()), NbtAccounter.unlimitedHeap());
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        dragon.discard();
        DragonBase loaded = ModEntities.TERRIBLE_TERROR.get().create(helper.getLevel());
        loaded.load(saved);
        helper.assertTrue(helper.getLevel().addFreshEntity(loaded), "The saved dragon could not be put back in the world");
        return loaded;
    }

    private static List<DragonPaint.Layer> layersSentWhenSeen(GameTestHelper helper, DragonBase dragon) {
        ServerPlayer visitor = SketchbookGameTests.player(helper, dragon);
        List<Packet<?>> sent = new ArrayList<>();
        SketchbookGameTests.capturePackets(visitor, sent);
        DragonPaint.onTrack(new PlayerEvent.StartTracking(visitor, dragon));
        return sent.stream().filter(ClientboundCustomPayloadPacket.class::isInstance).map(ClientboundCustomPayloadPacket.class::cast)
            .map(ClientboundCustomPayloadPacket::payload).filter(DragonPaint.Layer.class::isInstance).map(DragonPaint.Layer.class::cast).toList();
    }

    /** Splits paint over messages as the real client does. */
    private static void upload(ServerPlayer player, DragonBase dragon, byte[] data) {
        for (int start = 0; ; start += PART) {
            int end = Math.min(data.length, start + PART);
            send(player, dragon, start, end == data.length, Arrays.copyOfRange(data, start, end));
            if (end == data.length) return;
        }
    }

    private static void send(ServerPlayer player, DragonBase dragon, int offset, boolean last, byte[] data) {
        DragonPaint.receive(player, new DragonPaint.Chunk(dragon.getUUID(), offset, last, data));
    }

    /** A compressed layer holding exactly these numbers, right or wrong: normally the size and then every pixel. */
    private static byte[] layer(int... numbers) {
        var out = new ByteArrayOutputStream();
        try (var stream = new DataOutputStream(new DeflaterOutputStream(out))) {
            for (int number : numbers) stream.writeInt(number);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        return out.toByteArray();
    }

    private static int[] pixels(int width, int color) {
        int[] pixels = new int[width * width];
        for (int i = 0; i < pixels.length; i += 2) pixels[i] = color;
        return pixels;
    }

    private static int[] decode(byte[] data) {
        try {
            return DragonPaint.decode(data);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static void assertPaint(GameTestHelper helper, DragonBase dragon, int[] expected, String message) {
        helper.assertTrue(Arrays.equals(decode(dragon.getPersistentData().getByteArray(KEY)), expected), message);
    }

    private static void assertUnpainted(GameTestHelper helper, DragonBase dragon, String message) {
        helper.assertTrue(!dragon.getPersistentData().contains(KEY), message);
    }

    private static ServerPlayer creative(GameTestHelper helper, DragonBase dragon) {
        var level = helper.getLevel();
        ServerPlayer player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "DragonPainter"),
            ClientInformation.createDefault()) {
            @Override public boolean isCreative() { return true; }
        };
        player.setPos(dragon.position());
        SketchbookGameTests.capturePackets(player, new ArrayList<>());
        return player;
    }

    private DragonPaintGameTests() {}
}
