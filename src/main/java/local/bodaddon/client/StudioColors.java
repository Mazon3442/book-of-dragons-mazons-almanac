package local.bodaddon.client;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Color arithmetic for the Dragon Studio, all in display RGB (0xRRGGBB). */
final class StudioColors {
    static final int SHADES = 7;

    /** Hue, saturation and value of a color, each from 0 to 1. */
    static float[] hsv(int rgb) { return Color.RGBtoHSB(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, null); }

    private static float clamp(float v) { return Math.max(0, Math.min(1, v)); }

    /**
     * The color moved by whole shades. Pixel art shadows lean towards blue and highlights towards yellow, so hue and saturation
     * move a little along with the brightness.
     */
    static int shade(int rgb, int steps) {
        if (steps == 0) return rgb;
        float[] c = hsv(rgb);
        float target = steps < 0 ? 2/3f : 1/6f, turn = target - c[0];
        if (turn > .5f) turn--;
        if (turn < -.5f) turn++;
        float hue = c[0] + Math.signum(turn) * Math.min(Math.abs(turn), .02f * Math.abs(steps));
        float saturation = c[1] == 0 ? 0 : clamp(steps < 0 ? c[1] - .03f * steps : c[1] * (1 - .13f * steps));
        float value = steps < 0 ? c[2] * (float) Math.pow(.78, -steps) : c[2] + (1 - c[2]) * (1 - (float) Math.pow(.72, steps));
        return Color.HSBtoRGB(hue, saturation, clamp(value)) & 0xffffff;
    }

    /** Shades of a color from dark to light, with the color itself in the middle. */
    static int[] ramp(int rgb) {
        int[] shades = new int[SHADES];
        for (int i = 0; i < SHADES; i++) shades[i] = shade(rgb, i - SHADES / 2);
        return shades;
    }

    /** One shade darker or lighter. A color that is on the ramp moves along it, so shading stays within the chosen colors. */
    static int step(int rgb, int direction, int[] ramp) {
        for (int i = 0; i < ramp.length; i++)
            if (ramp[i] == rgb) return ramp[Math.max(0, Math.min(ramp.length - 1, i + direction))];
        return shade(rgb, direction);
    }

    private static int distance(int a, int b) {
        int r = (a >> 16 & 255) - (b >> 16 & 255), g = (a >> 8 & 255) - (b >> 8 & 255), l = (a & 255) - (b & 255);
        return 2 * r * r + 4 * g * g + 3 * l * l;
    }

    /** The colors that cover most of the skin and are clearly different from each other, sorted from dark to light within a hue. */
    static List<Integer> common(int[] rgb, int limit) {
        Map<Integer, Integer> exact = new HashMap<>();
        for (int color : rgb) exact.merge(color & 0xffffff, 1, Integer::sum);
        // Group near-identical colors, and let the most used one stand for its group.
        Map<Integer, int[]> groups = new HashMap<>();
        exact.forEach((color, count) -> {
            int[] group = groups.computeIfAbsent(color >> 4 & 0x0f0f0f, k -> new int[] {color, 0, 0});
            group[1] += count;
            if (count > group[2] || count == group[2] && color < group[0]) {
                group[0] = color;
                group[2] = count;
            }
        });
        List<int[]> ordered = new ArrayList<>(groups.values());
        ordered.sort(Comparator.<int[]>comparingInt(g -> -g[1]).thenComparingInt(g -> g[0]));
        List<Integer> chosen = new ArrayList<>();
        for (int apart = 9000; chosen.size() < limit && apart > 1000; apart /= 2) {
            for (int[] group : ordered) {
                if (chosen.size() >= limit) break;
                int closest = Integer.MAX_VALUE;
                for (int other : chosen) closest = Math.min(closest, distance(group[0], other));
                if (closest >= apart) chosen.add(group[0]);
            }
        }
        chosen.sort(Comparator.<Integer>comparingInt(c -> hsv(c)[1] < .15f ? -1 : (int) (hsv(c)[0] * 8))
            .thenComparingDouble(c -> hsv(c)[2]));
        return chosen;
    }

    /** How different two colors look, from 0 to about 1. Hue counts most, so every shade of one color stays close together. */
    static float difference(int a, int b) {
        float[] x = hsv(a), y = hsv(b);
        // The hue of a nearly grey or nearly black color means little.
        float strength = Math.min(1, Math.min(x[1] * x[2], y[1] * y[2]) * 6);
        float hue = Math.abs(x[0] - y[0]);
        hue = Math.min(hue, 1 - hue);
        return hue * 3 * strength + .5f * Math.abs(x[1] * x[2] - y[1] * y[2]) + .3f * Math.abs(x[2] - y[2]);
    }

    /** Recolors {@code pixel} the way {@code from} would become {@code to}, keeping how much lighter or darker the pixel was. */
    static int recolor(int pixel, int from, int to) {
        if (pixel == from) return to;
        float[] p = hsv(pixel), f = hsv(from), t = hsv(to);
        float saturation = f[1] < .05f ? t[1] : clamp(t[1] * Math.min(2, p[1] / f[1]));
        float value = f[2] < .05f ? clamp(t[2] + p[2] - f[2]) : clamp(t[2] * p[2] / f[2]);
        return Color.HSBtoRGB(t[0], saturation, value) & 0xffffff;
    }

    private StudioColors() {}
}
