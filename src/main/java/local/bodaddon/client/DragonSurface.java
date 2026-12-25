package local.bodaddon.client;

import java.util.Arrays;
import java.util.function.IntConsumer;
import org.joml.Vector3f;

/**
 * Where every skin pixel sits on the dragon in its rest pose. The brush uses it to reach around corners instead of into whatever
 * happens to be next to a pixel on the flat skin, and Mirror uses it to find the same spot on the other side.
 */
final class DragonSurface {
    private int count;
    private int[] texel = new int[4096];
    private float[] at = new float[4096 * 3], facing = new float[4096 * 3];
    private float sizeSum, areaSum;
    private int[] first, next;
    private float cell;
    private int[] mirror;
    private final int side;

    DragonSurface(int side) { this.side = side; }

    /** Half of a face as the preview draws it: where a skin pixel of it sits on the model. */
    private record Half(Vector3f origin, float u, float v, float du1, float dv1, float du2, float dv2, Vector3f right, Vector3f down, Vector3f normal) {
        /** Null if these corners span no skin or no surface, as at the pointed end of a wing membrane. */
        static Half of(Vector3f[] p, float[] u, float[] v, int j, int k, Vector3f outward) {
            float du1 = u[j] - u[0], dv1 = v[j] - v[0], du2 = u[k] - u[0], dv2 = v[k] - v[0];
            float det = du1 * dv2 - du2 * dv1;
            if (Math.abs(det) < 1e-4f) return null;
            Vector3f a = new Vector3f(p[j]).sub(p[0]), b = new Vector3f(p[k]).sub(p[0]);
            Vector3f normal = new Vector3f(a).cross(b);
            if (normal.lengthSquared() < 1e-12f) return null;
            normal.normalize();
            if (outward.dot(normal) < -1e-4f) normal.negate();
            Vector3f right = new Vector3f(a).mul(dv2 / det).sub(new Vector3f(b).mul(dv1 / det));
            Vector3f down = new Vector3f(b).mul(du1 / det).sub(new Vector3f(a).mul(du2 / det));
            return new Half(p[0], u[0], v[0], du1, dv1, du2, dv2, right, down, normal);
        }

        /** How far a spot on the skin is outside this half, in pixels. */
        float outside(float x, float y) {
            x -= u;
            y -= v;
            float det = du1 * dv2 - du2 * dv1, s = (x * dv2 - y * du2) / det, t = (y * du1 - x * dv1) / det;
            if (s >= 0 && t >= 0 && s + t <= 1) return 0;
            return Math.min(edge(x, y, 0, 0, du1, dv1), Math.min(edge(x, y, 0, 0, du2, dv2), edge(x, y, du1, dv1, du2, dv2)));
        }

        private static float edge(float x, float y, float x0, float y0, float x1, float y1) {
            float dx = x1 - x0, dy = y1 - y0, length = dx * dx + dy * dy;
            float along = length == 0 ? 0 : Math.max(0, Math.min(1, ((x - x0) * dx + (y - y0) * dy) / length));
            return (float) Math.hypot(x - x0 - along * dx, y - y0 - along * dy);
        }
    }

    /**
     * Adds one face with its corners in order: a side of a cube, or a wing membrane, which can be slanted or end in a point.
     * @return the index of its first sample, or -1 if the face has no pixels. Samples run along rows of the pixel rectangle.
     */
    int add(Vector3f[] p, float[] u, float[] v, int u0, int v0, int u1, int v1, Vector3f outward) {
        Half one = Half.of(p, u, v, 1, 2, outward), two = Half.of(p, u, v, 2, 3, outward);
        if (one == null && two == null || u1 <= u0 || v1 <= v0) return -1;
        int area = (u1 - u0) * (v1 - v0), start = count;
        if (count + area > texel.length) {
            int size = Math.max(texel.length * 2, count + area);
            texel = Arrays.copyOf(texel, size);
            at = Arrays.copyOf(at, size * 3);
            facing = Arrays.copyOf(facing, size * 3);
        }
        for (int y = v0; y < v1; y++) for (int x = u0; x < u1; x++) {
            float cx = x + .5f, cy = y + .5f;
            float first = one == null ? Float.MAX_VALUE : one.outside(cx, cy), second = two == null ? Float.MAX_VALUE : two.outside(cx, cy);
            Half half = first <= second ? one : two;
            // A pixel that reaches into the face has its middle at most .71 away. The others belong to a neighbor on the skin.
            boolean shown = Math.min(first, second) < .75f;
            texel[count] = shown ? y * side + x : -1;
            if (shown) {
                sizeSum += (half.right.length() + half.down.length()) * .5f;
                areaSum++;
            }
            float s = cx - half.u, t = cy - half.v;
            at[count * 3] = half.origin.x + half.right.x * s + half.down.x * t;
            at[count * 3 + 1] = half.origin.y + half.right.y * s + half.down.y * t;
            at[count * 3 + 2] = half.origin.z + half.right.z * s + half.down.z * t;
            facing[count * 3] = half.normal.x;
            facing[count * 3 + 1] = half.normal.y;
            facing[count * 3 + 2] = half.normal.z;
            count++;
        }
        return start;
    }

    /** Whether the face really shows this sample's pixel, or it only lies in the rectangle around a slanted face. */
    boolean shows(int sample) { return texel[sample] >= 0; }

    /** The usual width of a skin pixel on the model. */
    float pixel() { return areaSum == 0 ? 1 : sizeSum / areaSum; }

    float distance(int a, int b) {
        float x = at[a*3] - at[b*3], y = at[a*3+1] - at[b*3+1], z = at[a*3+2] - at[b*3+2];
        return (float) Math.sqrt(x*x + y*y + z*z);
    }

    private static int slot(int x, int y, int z, int mask) {
        int h = x * 0x9e3779b1 ^ y * 0x85ebca6b ^ z * 0xc2b2ae35;
        return (h ^ h >>> 15) & mask;
    }

    private int cell(float v) { return (int) Math.floor(v / cell); }

    private void index() {
        if (first != null) return;
        cell = pixel() * 2;
        first = new int[Math.max(1024, Integer.highestOneBit(Math.max(1, count)) * 2)];
        Arrays.fill(first, -1);
        next = new int[count];
        for (int i = 0; i < count; i++) {
            if (texel[i] < 0) continue;
            int slot = slot(cell(at[i*3]), cell(at[i*3+1]), cell(at[i*3+2]), first.length - 1);
            next[i] = first[slot];
            first[slot] = i;
        }
    }

    /** Calls {@code each} with every sample whose cell is within reach. Samples may be further away than {@code reach}, or repeat. */
    private void near(float x, float y, float z, float reach, IntConsumer each) {
        index();
        for (int cx = cell(x-reach); cx <= cell(x+reach); cx++)
            for (int cy = cell(y-reach); cy <= cell(y+reach); cy++)
                for (int cz = cell(z-reach); cz <= cell(z+reach); cz++)
                    for (int i = first[slot(cx,cy,cz,first.length-1)]; i >= 0; i = next[i])
                        if (cell(at[i*3]) == cx && cell(at[i*3+1]) == cy && cell(at[i*3+2]) == cz) each.accept(i);
    }

    /** Every skin pixel under a round brush centered on a sample. The far side of a thin wing is left alone. */
    void around(int center, int radius, IntConsumer each) {
        if (texel[center] < 0) return;
        each.accept(texel[center]);
        if (radius == 0) return;
        float size = pixel(), x = at[center*3], y = at[center*3+1], z = at[center*3+2];
        float nx = facing[center*3], ny = facing[center*3+1], nz = facing[center*3+2];
        float limit = (radius * radius + radius + .01f) * size * size;
        near(x, y, z, (float) Math.sqrt(limit), i -> {
            float dx = at[i*3]-x, dy = at[i*3+1]-y, dz = at[i*3+2]-z;
            if (dx*dx + dy*dy + dz*dz <= limit && facing[i*3]*nx + facing[i*3+1]*ny + facing[i*3+2]*nz > -.25f)
                each.accept(texel[i]);
        });
    }

    /** The same skin pixel on the dragon's other side, or -1 where the two sides do not match. */
    int mirror(int uv) {
        if (mirror == null) buildMirror();
        return mirror[uv];
    }

    private void buildMirror() {
        // Models are built around x = 0. If this one is not, fall back to the middle of the model.
        float min = Float.MAX_VALUE, max = -Float.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            if (texel[i] < 0) continue;
            min = Math.min(min, at[i*3]);
            max = Math.max(max, at[i*3]);
        }
        float middle = (min + max) / 2;
        int step = Math.max(1, count / 2000), zero = 0, center = 0;
        float[] distance = {0};
        for (int i = 0; i < count; i += step) {
            if (texel[i] < 0) continue;
            if (opposite(i, 0, 1.5f, distance) >= 0) zero++;
            if (opposite(i, middle, 1.5f, distance) >= 0) center++;
        }
        float plane = center > zero * 1.1f ? middle : 0;
        int[] found = new int[side * side];
        float[] best = new float[side * side];
        Arrays.fill(found, -1);
        Arrays.fill(best, Float.MAX_VALUE);
        for (int i = 0; i < count; i++) {
            if (texel[i] < 0) continue;
            int other = opposite(i, plane, 1.5f, distance);
            // The two sides are not always built to the pixel, so look a little further before giving up.
            if (other < 0) other = opposite(i, plane, 3, distance);
            if (other >= 0 && distance[0] < best[texel[i]]) {
                best[texel[i]] = distance[0];
                found[texel[i]] = texel[other];
            }
        }
        mirror = found;
    }

    private int opposite(int i, float plane, float pixels, float[] distance) {
        float x = 2 * plane - at[i*3], y = at[i*3+1], z = at[i*3+2], reach = pixel() * pixels;
        float nx = -facing[i*3], ny = facing[i*3+1], nz = facing[i*3+2];
        int[] found = {-1};
        distance[0] = reach;
        near(x, y, z, reach, j -> {
            float dx = at[j*3]-x, dy = at[j*3+1]-y, dz = at[j*3+2]-z;
            float turned = 1 - (facing[j*3]*nx + facing[j*3+1]*ny + facing[j*3+2]*nz);
            // Prefer the surface that faces the same way, but accept its back: flat fins and wings can have only one side.
            float score = (float) Math.sqrt(dx*dx + dy*dy + dz*dz) + turned * reach * .25f;
            if (score < distance[0] || score == distance[0] && found[0] >= 0 && texel[j] < texel[found[0]]) {
                distance[0] = score;
                found[0] = j;
            }
        });
        return found[0];
    }
}
