package local.bodaddon.client;

import com.mojang.blaze3d.systems.RenderSystem;
import local.bodaddon.BodAddon;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * The look of the Dragon Studio. The screen itself stays neutral so the paint is the only strong color on it: slate plates, bone
 * for whatever is switched on, and the Dragon Editor's red cloth for the one button that changes the dragon.
 */
final class StudioArt {
    static final int BACK = 0xff1b1e26, BONE = 0xffebe3d0, INK = 0xff22252d, MUTED = 0xffa2a5ad, OFF = 0xff6d717b,
        EDGE = 0xff0f1116, WELL = 0xff14161c, PANEL = 0xff232731, RIM = 0xff3a4150, LINE = 0xff4b5464;

    enum Plate {
        NORMAL(0xff2d323d, LINE, 0xff20242d), HOVER(0xff3b4250, 0xff66718a, 0xff2a2f3a),
        ON(BONE, 0xfffffaf0, 0xffb3aa94), CLOTH(0xff8c1f2b, 0xffb9384a, 0xff5a121b), CLOTH_HOVER(0xffa52a38, 0xffd04c5f, 0xff6b1822);

        private final int fill, light, dark;
        Plate(int fill, int light, int dark) {
            this.fill = fill;
            this.light = light;
            this.dark = dark;
        }
    }

    static String text(String key, Object... args) { return Component.translatable("bodaddon.studio." + key, args).getString(); }

    static void plate(GuiGraphics g, int x, int y, int w, int h, Plate look) {
        g.fill(x, y, x+w, y+h, EDGE);
        g.fill(x+1, y+1, x+w-1, y+h-1, look.fill);
        g.fill(x+1, y+1, x+w-1, y+2, look.light);
        g.fill(x+1, y+h-2, x+w-1, y+h-1, look.dark);
    }

    static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x+w, y+h, EDGE);
        g.fill(x+1, y+1, x+w-1, y+h-1, PANEL);
        g.fill(x+1, y+1, x+w-1, y+2, RIM);
    }

    static void well(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x+w, y+h, EDGE);
        g.fill(x+1, y+1, x+w-1, y+h-1, color);
    }

    static void icon(GuiGraphics g, String name, int x, int y, int w, int h, int color) {
        RenderSystem.enableBlend();   // sprites are drawn without it, which would make the faint parts of an icon solid
        g.setColor((color >> 16 & 255) / 255f, (color >> 8 & 255) / 255f, (color & 255) / 255f, 1);
        g.blitSprite(ResourceLocation.fromNamespaceAndPath(BodAddon.MOD_ID, "studio/" + name), x, y, w, h);
        g.setColor(1, 1, 1, 1);
        RenderSystem.disableBlend();
    }

    private StudioArt() {}
}
