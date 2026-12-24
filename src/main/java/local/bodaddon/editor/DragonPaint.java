package local.bodaddon.editor;

import java.io.*;
import java.util.*;
import java.util.zip.*;

import local.bodaddon.BodAddon;
import local.bodaddon.Safeguard;
import net.magister.bookofdragons.entity.base.dragon.DragonBase;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * One transparent paint layer per dragon. Zero restores the genetic skin. If painting is switched off, the layers stay saved on
 * their dragons and show again once it works.
 */
@EventBusSubscriber(modid = BodAddon.MOD_ID)
public final class DragonPaint {
    private static final String KEY = "bodaddon_paint";
    private static final int PART = 28000, LIMIT = 512 * 512 * 4 + 2048;
    private static final Map<ServerPlayer, Upload> pending = new WeakHashMap<>();
    private record Upload(UUID dragon, ByteArrayOutputStream bytes) {}

    public record Chunk(UUID dragon, int offset, boolean last, byte[] data) implements CustomPacketPayload {
        static final Type<Chunk> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(BodAddon.MOD_ID, "paint_chunk"));
        static final StreamCodec<RegistryFriendlyByteBuf, Chunk> CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, Chunk::dragon, ByteBufCodecs.VAR_INT, Chunk::offset,
            ByteBufCodecs.BOOL, Chunk::last, ByteBufCodecs.byteArray(PART), Chunk::data, Chunk::new);
        public Type<Chunk> type() { return TYPE; }
    }

    public record Layer(UUID dragon, byte[] data) implements CustomPacketPayload {
        static final Type<Layer> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(BodAddon.MOD_ID, "paint_layer"));
        static final StreamCodec<RegistryFriendlyByteBuf, Layer> CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, Layer::dragon, ByteBufCodecs.byteArray(LIMIT), Layer::data, Layer::new);
        public Type<Layer> type() { return TYPE; }
    }

    static void register(PayloadRegistrar registrar) {
        registrar.playToServer(Chunk.TYPE, Chunk.CODEC, (c, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer p) Safeguard.run(Safeguard.Feature.PAINTING, () -> receive(p, c));
        }));
        registrar.playToClient(Layer.TYPE, Layer.CODEC, (layer, ctx) -> ctx.enqueueWork(() ->
            local.bodaddon.client.PaintedSkins.receive(layer)));
    }

    public static byte[] encode(int[] pixels) {
        if (Arrays.stream(pixels).allMatch(p -> p == 0)) return new byte[0];
        var out = new ByteArrayOutputStream();
        try (var stream = new DataOutputStream(new DeflaterOutputStream(out))) {
            stream.writeInt(pixels.length);
            for (int pixel : pixels) stream.writeInt(pixel);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        return out.toByteArray();
    }

    public static int[] decode(byte[] data) throws IOException {
        if (data.length == 0) return new int[0];
        try (var stream = new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(data)))) {
            int size = stream.readInt();
            if (size <= 0 || size > 512 * 512) throw new IOException("Invalid skin size");
            int[] pixels = new int[size];
            for (int i = 0; i < size; i++) {
                int pixel = stream.readInt();
                if (pixel != 0 && pixel >>> 24 != 255) throw new IOException("Invalid paint alpha");
                pixels[i] = pixel;
            }
            if (stream.read() != -1) throw new IOException("Trailing skin data");
            return pixels;
        }
    }

    public static void send(UUID dragon, int[] pixels) {
        byte[] data = encode(pixels);
        for (int start = 0; ; start += PART) {
            int end = Math.min(data.length, start + PART);
            PacketDistributor.sendToServer(new Chunk(dragon, start, end == data.length, Arrays.copyOfRange(data, start, end)));
            if (end == data.length) return;
        }
    }

    private static void receive(ServerPlayer player, Chunk c) {
        if (!player.isCreative() || !(player.serverLevel().getEntity(c.dragon) instanceof DragonBase dragon)
                || dragon.distanceToSqr(player) > DragonEdits.REACH_SQ) return;
        Upload upload = c.offset == 0 ? new Upload(c.dragon, new ByteArrayOutputStream()) : pending.remove(player);
        if (upload == null || !upload.dragon.equals(c.dragon) || upload.bytes.size() != c.offset
                || c.offset + c.data.length > LIMIT) return;
        upload.bytes.writeBytes(c.data);
        if (!c.last) {
            pending.put(player, upload);
            return;
        }
        pending.remove(player);
        byte[] data = upload.bytes.toByteArray();
        try {
            decode(data);
        } catch (IOException invalid) {
            return;
        }
        if (data.length == 0) dragon.getPersistentData().remove(KEY);
        else dragon.getPersistentData().putByteArray(KEY, data);
        PacketDistributor.sendToPlayersTrackingEntity(dragon, new Layer(c.dragon, data));
    }

    @SubscribeEvent
    public static void onTrack(PlayerEvent.StartTracking event) {
        Safeguard.run(Safeguard.Feature.PAINTING, () -> {
            if (event.getEntity() instanceof ServerPlayer player && event.getTarget() instanceof DragonBase dragon) {
                byte[] data = dragon.getPersistentData().getByteArray(KEY);
                if (data.length > 0 && data.length <= LIMIT)
                    PacketDistributor.sendToPlayer(player, new Layer(dragon.getUUID(), data));
            }
        });
    }
}
