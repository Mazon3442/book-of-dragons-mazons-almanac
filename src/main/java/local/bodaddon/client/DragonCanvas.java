package local.bodaddon.client;

import java.util.*;
import java.util.function.IntConsumer;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import net.magister.bookofdragons.entity.base.dragon.DragonBase;
import net.magister.liberanimalium.anim.core.model.Model;
import net.magister.liberanimalium.anim.core.model.ModelMath;
import net.magister.liberanimalium.anim.core.rig.Rig;
import net.magister.liberanimalium.anim.core.rig.Skeleton;
import net.magister.liberanimalium.anim.rig.BoneMatrices;
import net.magister.liberanimalium.render.CompiledBodies;
import net.minecraft.util.Mth;

/** The dragon's model, held still in one pose. Depth and UV are rasterized together so a click always
 * addresses the same texel as the preview, even on the back of a wing. */
final class DragonCanvas {
    /** The group for cubes that belong to no bone. */
    private static final String MEMBRANE = "Membrane";
    private record Vertex(Vector3f point, int corner, float u, float v) {}
    /** {@code sample} is where the face's pixels start in the surface, laid out in rows from (left, top), or -1. */
    private record Face(Vertex[] vertices, int region, int bone, int sample, int left, int top, int right, int bottom) {}
    private final List<Face> faces = new ArrayList<>();
    /** Whole dragon, then the regions this dragon has, then its bones by their own names. */
    final List<String> names = new ArrayList<>();
    final List<BitSet> masks = new ArrayList<>();
    /** How many of {@link #names} are listed as parts. The bones after them can still be picked one by one. */
    final int regions;
    private final DragonRegion[] regionAt, boneRegion;
    final CompiledBodies.Body body;
    private final Model model;
    private final Rig rig;
    final boolean[] hidden;
    final int side;
    final int[] base;
    int[] paint;
    int selected, width, height;
    /** What each preview pixel shows: the skin pixel, or -1, and the region, bone and face it belongs to. */
    int[] texel, part, bone;
    private int[] face;
    private float[] depth;
    float[] light;
    final DragonSurface surface;
    private final Vector3f center = new Vector3f();
    private float span, uvX, uvY, uvSpan;
    private BitSet open = new BitSet();
    /** Counts projections, so callers know when a screen position went stale. */
    int projection;
    float yaw, pitch, zoom, panX, panY;
    boolean flat;

    DragonCanvas(DragonBase dragon, int side, int[] base, int[] saved) {
        this.side = side;
        this.base = base;
        surface = new DragonSurface(side);
        paint = saved != null && saved.length == base.length ? saved.clone() : new int[base.length];
        body = CompiledBodies.of(dragon.getId(), dragon.speciesId());
        model = body.model();
        rig = body.rig();
        boneRegion = regionsOf(rig);
        Matrix4f[] transforms = transforms(rig, DragonPose.REST.skeleton(body));
        EnumSet<DragonRegion> present = EnumSet.noneOf(DragonRegion.class);
        for (int cube = 0; cube < model.cubes(); cube++) present.add(regionOf(cube));
        names.add("Whole dragon");
        masks.add(new BitSet());
        List<DragonRegion> listed = new ArrayList<>(List.of(DragonRegion.WHOLE));
        for (DragonRegion region : present) {
            listed.add(region);
            names.add(region.name());
            masks.add(new BitSet());
        }
        regionAt = listed.toArray(new DragonRegion[0]);
        regions = regionAt.length;
        hidden = new boolean[regions];
        for (int cube = 0; cube < model.cubes(); cube++) {
            int bone = model.boneOf(cube);
            int region = listed.indexOf(regionOf(cube));
            String name = bone >= 0 && bone < rig.size() ? rig.bone(bone).name() : MEMBRANE;
            int group = names.subList(regions, names.size()).indexOf(name);
            if (group < 0) {
                group = names.size();
                names.add(name);
                masks.add(new BitSet());
            } else group += regions;
            List<Vertex[]> quads = new ArrayList<>();
            Vector3f middle = new Vector3f();
            for (int face = 0; face < 6; face++) {
                if ((model.faceMask(cube) & (1 << face)) == 0) continue;
                Vertex[] quad = new Vertex[4];
                for (int i = 0; i < 4; i++) {
                    int corner = model.faceCorner(cube, face, i);
                    if (model.follow(corner) < 0 || model.follow(corner) >= transforms.length) break;
                    Vector3f p = ModelMath.corner(model, corner, transforms, new Vector3f());
                    quad[i] = new Vertex(p, corner, model.u(cube, face, i) * side, model.v(cube, face, i) * side);
                    middle.add(p);
                }
                if (quad[3] != null) quads.add(quad);
            }
            middle.div(Math.max(1, quads.size() * 4));
            for (Vertex[] quad : quads) addFace(quad, region, group, middle);
        }
        if (faces.isEmpty()) throw new IllegalStateException("Missing dragon mesh");
        for (int i = 0; i < base.length; i++) if (base[i] >>> 24 != 0) masks.get(0).set(i);
        for (BitSet mask : masks) mask.and(masks.get(0));
        resetView();
    }

    private void addFace(Vertex[] quad, int region, int bone, Vector3f middle) {
        float x0 = side, y0 = side, x1 = 0, y1 = 0;
        float[] u = new float[4], v = new float[4];
        Vector3f[] points = new Vector3f[4];
        Vector3f outward = new Vector3f();
        for (int i = 0; i < 4; i++) {
            points[i] = quad[i].point;
            u[i] = quad[i].u;
            v[i] = quad[i].v;
            outward.add(points[i]);
            x0 = Math.min(x0, u[i]);
            y0 = Math.min(y0, v[i]);
            x1 = Math.max(x1, u[i]);
            y1 = Math.max(y1, v[i]);
        }
        outward.mul(.25f).sub(middle);
        int left = Mth.clamp(Math.round(x0), 0, side), right = Mth.clamp(Math.round(x1), 0, side);
        int top = Mth.clamp(Math.round(y0), 0, side), bottom = Mth.clamp(Math.round(y1), 0, side);
        int sample = surface.add(points, u, v, left, top, right, bottom, outward);
        faces.add(new Face(quad, region, bone, sample, left, top, right, bottom));
        for (int y = top, i = sample; y < bottom; y++) for (int x = left; x < right; x++) {
            if (sample >= 0 && !surface.shows(i++)) continue;
            masks.get(region).set(y * side + x);
            masks.get(bone).set(y * side + x);
        }
    }

    private static DragonRegion[] regionsOf(Rig rig) {
        DragonRegion[] found = new DragonRegion[rig.size()];
        for (int i = 0; i < found.length; i++) regionOf(rig, i, found);
        return found;
    }

    /** By the bone's name, or by the bone it hangs from: a claw on a wing is part of that wing. */
    private static DragonRegion regionOf(Rig rig, int bone, DragonRegion[] found) {
        if (bone < 0 || bone >= found.length) return DragonRegion.BODY;
        if (found[bone] != null) return found[bone];
        DragonRegion own = DragonRegion.of(rig.bone(bone).name());
        int parent = rig.bone(bone).parent();
        if (own == null || own == DragonRegion.LEGS || own == DragonRegion.WINGS) {
            DragonRegion above = regionOf(rig, parent, found);
            if (own == null || above == DragonRegion.LEFT_WING || above == DragonRegion.RIGHT_WING) own = above;
        }
        return found[bone] = own;
    }

    /** A membrane belongs to no bone itself, but its corners follow the bones that stretch it. */
    private DragonRegion regionOf(int cube) {
        int bone = model.boneOf(cube);
        for (int face = 0; face < 6 && bone < 0; face++)
            if ((model.faceMask(cube) & (1 << face)) != 0) bone = model.follow(model.faceCorner(cube, face, 0));
        return bone >= 0 && bone < boneRegion.length ? boneRegion[bone] : DragonRegion.BODY;
    }

    private static Matrix4f[] transforms(Rig rig, Skeleton skeleton) {
        var layout = BoneMatrices.of(skeleton);
        var pose = layout.newPalette();
        layout.compute(pose);
        Matrix4f[] transforms = new Matrix4f[rig.size()];
        for (var bone : rig.bones()) transforms[bone.index()] = pose[layout.indexOf(bone.name())];
        return transforms;
    }

    /** Stands the model in one of the dragon's own animations, or back in its rest pose. Painting works the same in any pose. */
    void pose(DragonPose pose) {
        Matrix4f[] transforms = transforms(rig, pose.skeleton(body));
        for (Face face : faces) for (Vertex vertex : face.vertices) ModelMath.corner(model, vertex.corner, transforms, vertex.point);
        resetView();
    }

    /** The region at a place in the part list, or null for a single bone. */
    DragonRegion region(int index) { return index < regions ? regionAt[index] : null; }

    private boolean shown(Face f) {
        return !hidden[f.region] && (selected == 0 || selected == f.region || selected == f.bone);
    }

    /** Call after changing {@link #hidden}. */
    void visibilityChanged() {
        open = new BitSet();
        for (int i = 1; i < regions; i++) if (!hidden[i]) open.or(masks.get(i));
        open.and(masks.get(selected));
    }

    void resetView() {
        visibilityChanged();
        Vector3f min = new Vector3f(Float.MAX_VALUE), max = new Vector3f(-Float.MAX_VALUE);
        float u0 = side, v0 = side, u1 = 0, v1 = 0;
        for (Face face : faces) {
            if (selected != 0 && selected != face.region && selected != face.bone) continue;
            for (Vertex vertex : face.vertices) {
                min.min(vertex.point);
                max.max(vertex.point);
                u0 = Math.min(u0, vertex.u);
                v0 = Math.min(v0, vertex.v);
                u1 = Math.max(u1, vertex.u);
                v1 = Math.max(v1, vertex.v);
            }
        }
        center.set(min).add(max).mul(.5f);
        max.sub(min);
        span = Math.max(.001f, max.get(max.maxComponent()));
        uvX = selected == 0 ? side*.5f : (u0+u1)*.5f;
        uvY = selected == 0 ? side*.5f : (v0+v1)*.5f;
        uvSpan = selected == 0 ? side : Math.max(1, Math.max(u1-u0,v1-v0)*1.1f);
        yaw = 1.1f;
        pitch = .38f;
        zoom = 1;
        panX = panY = 0;
    }

    int color(int i) { return paint[i] == 0 ? base[i] : paint[i]; }
    /** Whether a skin pixel is on the selected part and not hidden. */
    boolean allowed(int i) { return i >= 0 && open.get(i); }
    /** Whether the dragon has skin here at all. */
    boolean skin(int i) { return i >= 0 && masks.get(0).get(i); }

    /** Preview pixels per unit of the model, and per skin pixel. */
    private float scale() { return Math.min(width, height * (selected == 0 ? 1.55f : 1f)) * .84f * zoom / span; }
    float pixelSize() { return flat ? Math.min(width,height) * zoom / uvSpan : scale() * surface.pixel(); }

    /** The surface sample a preview pixel shows, or -1. */
    private int sample(int pixel) {
        if (flat || texel[pixel] < 0) return -1;
        Face f = faces.get(face[pixel]);
        int x = texel[pixel] % side, y = texel[pixel] / side;
        if (f.sample < 0 || x < f.left || x >= f.right || y < f.top || y >= f.bottom) return -1;
        return f.sample + (y - f.top) * (f.right - f.left) + x - f.left;
    }

    /** Whether two preview pixels are on one face, so a line between their skin pixels stays on it. */
    boolean sameFace(int a, int b) { return flat || face[a] == face[b]; }

    /** Whether the dragon's surface runs on from one preview pixel to another, instead of jumping to something behind it. */
    boolean connected(int from, int to) {
        int a = sample(from), b = sample(to);
        if (a < 0 || b < 0) return true;
        double apart = Math.hypot(from % width - to % width, from / width - to / width);
        return surface.distance(a, b) <= 2.5f * surface.pixel() + 3 * apart / scale();
    }

    /** Every skin pixel under a round brush at a preview pixel, or at another skin pixel {@code uv} of the same face. */
    void brush(int pixel, int uv, int radius, IntConsumer each) {
        int sample = sample(pixel);
        if (sample >= 0) {
            Face f = faces.get(face[pixel]);
            surface.around(f.sample + (uv/side - f.top) * (f.right - f.left) + uv%side - f.left, radius, each);
            return;
        }
        for (int dy = -radius; dy <= radius; dy++) for (int dx = -radius; dx <= radius; dx++) {
            int x = uv % side + dx, y = uv / side + dy;
            if (dx*dx + dy*dy <= radius*radius + radius && x >= 0 && x < side && y >= 0 && y < side) each.accept(y * side + x);
        }
    }

    /** The middle of a skin pixel on the preview, or -1 while it cannot be seen. */
    int find(int uv) {
        long x = 0, y = 0;
        int count = 0, close = -1;
        for (int i = 0; i < texel.length; i++) if (texel[i] == uv) {
            x += i % width;
            y += i / width;
            count++;
        }
        if (count == 0) return -1;
        double best = Double.MAX_VALUE;
        for (int i = 0; i < texel.length; i++) if (texel[i] == uv) {
            double away = Math.hypot(i % width - x / (double) count, i / width - y / (double) count);
            if (away < best) {
                best = away;
                close = i;
            }
        }
        return close;
    }

    // Read the pre-stroke snapshot so overlapping stamps never compound with mouse speed.
    void soften(int index, int[] snapshot, int strength, boolean preserveEdges) {
        int center = snapshot[index] == 0 ? base[index] : snapshot[index];
        int red = center & 255, green = center >> 8 & 255, blue = center >> 16 & 255;
        int dr = 0, dg = 0, db = 0, total = 0;
        boolean inside = allowed(index);   // Mirror also softens pixels outside the selected part
        for (int y=-1; y<=1; y++) for (int x=-1; x<=1; x++) {
            if (index%side+x < 0 || index%side+x >= side) continue;
            int i = index + y*side + x;
            if (inside ? !allowed(i) : !skin(i)) continue;
            int pixel = snapshot[i] == 0 ? base[i] : snapshot[i];
            int r = (pixel & 255)-red, g = (pixel >> 8 & 255)-green, b = (pixel >> 16 & 255)-blue;
            int weight = (2-Math.abs(x))*(2-Math.abs(y));
            if (preserveEdges) {
                int contrast = Math.max(Math.abs(r),Math.max(Math.abs(g),Math.abs(b)));
                weight *= Math.max(0, 80-contrast);
            }
            dr += r*weight;
            dg += g*weight;
            db += b*weight;
            total += weight;
        }
        float amount = strength/(100f*total);
        int result = 0xff000000 | Math.round(red+dr*amount) | Math.round(green+dg*amount)<<8
            | Math.round(blue+db*amount)<<16;
        paint[index] = result == (center | 0xff000000) ? snapshot[index] : result;
    }

    void project(int w, int h) {
        projection++;
        if (width != w || height != h) {
            width = w;
            height = h;
            texel = new int[w*h];
            part = new int[w*h];
            bone = new int[w*h];
            face = new int[w*h];
            depth = new float[w*h];
            light = new float[w*h];
        }
        Arrays.fill(texel, -1);
        Arrays.fill(depth, Float.NEGATIVE_INFINITY);
        float cx = w * .5f + panX, cy = h * .5f + panY;
        if (flat) {
            float scale = Math.min(w,h) * zoom / uvSpan;
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                int u = Mth.floor((x + .5f - cx) / scale + uvX);
                int v = Mth.floor((y + .5f - cy) / scale + uvY);
                if (u >= 0 && v >= 0 && u < side && v < side && allowed(v*side+u)) {
                    texel[y*w+x] = v*side+u;
                    light[y*w+x] = 1;
                    part[y*w+x] = bone[y*w+x] = selected;
                }
            }
            return;
        }
        float scale = scale();
        var view = new Matrix4f().translation(cx,cy,0).scale(scale,-scale,scale)
            .rotateX(pitch).rotateY(yaw).translate(-center.x,-center.y,-center.z);
        Vector3f[] p = {new Vector3f(), new Vector3f(), new Vector3f(), new Vector3f()};
        for (int n = 0; n < faces.size(); n++) {
            Face f = faces.get(n);
            if (!shown(f)) continue;
            for (int i = 0; i < 4; i++) view.transformPosition(f.vertices[i].point, p[i]);
            triangle(f, n, p, 1, 2);
            triangle(f, n, p, 2, 3);
        }
    }

    private void triangle(Face f, int n, Vector3f[] p, int j, int k) {
        Vector3f a = p[0], b = p[j], c = p[k];
        float bx = b.x-a.x, by = b.y-a.y, dx = c.x-a.x, dy = c.y-a.y;
        float det = bx*dy-by*dx;
        if (Math.abs(det) < .0001f) return;
        int x0 = Math.max(0, Mth.floor(Math.min(a.x, Math.min(b.x,c.x))));
        int y0 = Math.max(0, Mth.floor(Math.min(a.y, Math.min(b.y,c.y))));
        int x1 = Math.min(width, Mth.ceil(Math.max(a.x, Math.max(b.x,c.x))));
        int y1 = Math.min(height, Mth.ceil(Math.max(a.y, Math.max(b.y,c.y))));
        Vertex va = f.vertices[0], vb = f.vertices[j], vc = f.vertices[k];
        float nx = by*(c.z-a.z) - dy*(b.z-a.z), ny = dx*(b.z-a.z) - bx*(c.z-a.z);
        float shade = .77f + .26f * (float)((.65f*det - .35f*nx - .67f*ny) * Math.signum(det)
            / Math.sqrt(nx*nx + ny*ny + det*det));
        for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) {
            float s = ((x+.5f-a.x)*dy - (y+.5f-a.y)*dx)/det;
            float t = ((y+.5f-a.y)*bx - (x+.5f-a.x)*by)/det;
            if (s < 0 || t < 0 || s+t > 1) continue;
            int index = y*width+x;
            float z = a.z + s*(b.z-a.z) + t*(c.z-a.z);
            if (z <= depth[index]) continue;
            int u = Mth.clamp((int)(va.u+s*(vb.u-va.u)+t*(vc.u-va.u)),0,side-1);
            int v = Mth.clamp((int)(va.v+s*(vb.v-va.v)+t*(vc.v-va.v)),0,side-1);
            if (!allowed(v*side+u)) continue;
            depth[index] = z;
            texel[index] = v*side+u;
            light[index] = shade;
            part[index] = f.region;
            bone[index] = f.bone;
            face[index] = n;
        }
    }
}
