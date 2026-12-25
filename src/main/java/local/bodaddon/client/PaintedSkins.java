package local.bodaddon.client;

import java.io.IOException;
import java.util.*;
import com.mojang.blaze3d.platform.NativeImage;
import local.bodaddon.BodAddon;
import local.bodaddon.Safeguard;
import local.bodaddon.editor.DragonPaint;
import net.magister.liberanimalium.render.FaunaRenderer;
import net.magister.bookofdragons.entity.base.dragon.DragonBase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

@EventBusSubscriber(modid = BodAddon.MOD_ID, value = Dist.CLIENT)
public final class PaintedSkins {
    private static final Map<UUID, PaintedSkins> skins = new HashMap<>();
    /** Set the first time FAUNA Engine calls our hook, {@link local.bodaddon.spatial.mixin.DragonPaintMixin}. */
    private static boolean hooked;
    private final int[] paint;
    private ResourceLocation base, texture;

    private PaintedSkins(int[] paint) { this.paint = paint; }

    public static void receive(DragonPaint.Layer layer) {
        Safeguard.run(Safeguard.Feature.PAINTING, () -> store(layer));
    }

    private static void store(DragonPaint.Layer layer) {
        try {
            int[] pixels = DragonPaint.decode(layer.data());
            release(layer.dragon());
            if (pixels.length > 0) skins.put(layer.dragon(), new PaintedSkins(pixels));
            if (Minecraft.getInstance().screen instanceof DragonStudio studio) studio.saved(layer.dragon(), pixels);
        } catch (IOException ex) {
            BodAddon.LOGGER.warn("Unreadable dragon paint", ex);
        }
    }

    private static void release(UUID id) {
        PaintedSkins old = skins.remove(id);
        if (old != null && old.texture != null) Minecraft.getInstance().getTextureManager().release(old.texture);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide) return;
        Runnable forget = () -> {
            if (event.getEntity() instanceof DragonBase d) release(d.getUUID());
        };
        Safeguard.run(Safeguard.Feature.PAINTING, forget, forget);   // textures are freed even once painting is off
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        Runnable forget = () -> List.copyOf(skins.keySet()).forEach(PaintedSkins::release);
        Safeguard.run(Safeguard.Feature.PAINTING, forget, forget);
    }

    static NativeImage read(ResourceLocation id) throws IOException {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getTextureManager().getTexture(id) instanceof DynamicTexture dynamic && dynamic.getPixels() != null) {
            NativeImage src = dynamic.getPixels();
            NativeImage copy = new NativeImage(src.getWidth(), src.getHeight(), false);
            copy.copyFrom(src);
            return copy;
        }
        try (var in = mc.getResourceManager().open(id)) {
            return NativeImage.read(in);
        }
    }

    static void open(Screen parent, DragonBase dragon) {
        Safeguard.run(Safeguard.Feature.PAINTING, () -> openStudio(parent, dragon));
        if (!Safeguard.isOn(Safeguard.Feature.PAINTING)) unavailable();
    }

    private static void unavailable() {
        Minecraft.getInstance().player.displayClientMessage(net.minecraft.network.chat.Component.translatable("bodaddon.studio.unavailable"), true);
    }

    private static void openStudio(Screen parent, DragonBase dragon) {
        ResourceLocation id = FaunaRenderer.getTextureLocationCached(dragon);
        if (!hooked) {
            // The call above runs our hook if it attached. Without it, paint would save but never show.
            Safeguard.disable(Safeguard.Feature.PAINTING, "its hook into FAUNA Engine's dragon renderer did not attach");
            return;
        }
        PaintedSkins skin = skins.get(dragon.getUUID());
        try (NativeImage image = read(skin == null || skin.base == null ? id : skin.base)) {
            if (image.getWidth() != image.getHeight() || image.getWidth() > 512 || image.getWidth() < 16)
                throw new IOException("Unsupported skin dimensions");
            Minecraft.getInstance().setScreen(new DragonStudio(parent, dragon, image, skin == null ? null : skin.paint));
        } catch (IOException | RuntimeException ex) {
            BodAddon.LOGGER.warn("Cannot open skin", ex);
            unavailable();
        }
    }

    public static ResourceLocation resolve(Entity animal, ResourceLocation original) {
        hooked = true;
        if (original == null || skins.isEmpty()) return original;
        return Safeguard.call(Safeguard.Feature.PAINTING, () -> painted(animal, original), original);
    }

    private static ResourceLocation painted(Entity animal, ResourceLocation original) {
        PaintedSkins skin = skins.get(animal.getUUID());
        if (skin == null) return original;
        var manager = Minecraft.getInstance().getTextureManager();
        if (!original.equals(skin.base)) {
            if (skin.texture != null) manager.release(skin.texture);
            skin.base = original;
            skin.texture = null;
            try (NativeImage image = read(original)) {
                int w = image.getWidth();
                if (w * image.getHeight() != skin.paint.length) return original;
                DynamicTexture composed = new DynamicTexture(w, image.getHeight(), false);
                for (int i = 0; i < skin.paint.length; i++) {
                    int pixel = image.getPixelRGBA(i % w, i / w);
                    if (skin.paint[i] != 0 && pixel >>> 24 != 0)
                        pixel = (pixel & 0xff000000) | (skin.paint[i] & 0xffffff);
                    composed.getPixels().setPixelRGBA(i % w, i / w, pixel);
                }
                composed.upload();
                skin.texture = manager.register("bodaddon_paint", composed);
            } catch (IOException ex) {
                BodAddon.LOGGER.warn("Cannot compose dragon skin", ex);
            }
        }
        return skin.texture == null ? original : skin.texture;
    }
}
