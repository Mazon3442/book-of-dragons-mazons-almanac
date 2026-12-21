package local.bodaddon.client;

import java.util.*;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import net.magister.bookofdragons.entity.base.dragon.DragonBase;
import net.magister.liberanimalium.anim.core.model.ModelMath;
import net.magister.liberanimalium.anim.core.rig.Skeleton;
import net.magister.liberanimalium.anim.rig.BoneMatrices;
import net.magister.liberanimalium.render.CompiledBodies;
import net.minecraft.util.Mth;

/** Freeze the rig in its rest pose. Depth and UV are rasterized together so a click always
 * addresses the same texel as the preview, even on the back of a wing. */
final class DragonCanvas {
    private record Vertex(Vector3f point, float u, float v) {}
    private record Face(Vertex[] vertices, int part) {}
    private final List<Face> faces = new ArrayList<>();
    final List<String> names = new ArrayList<>();
    final List<BitSet> masks = new ArrayList<>();
    final int side;
    final int[] base;
    int[] paint;
    int selected, width, height;
    int[] texel, part;
    private float[] depth;
    float[] light;
    private final Vector3f center = new Vector3f();
    private float span, uvX, uvY, uvSpan;
    float yaw, pitch, zoom, panX, panY;
    boolean flat;

    DragonCanvas(DragonBase dragon, int side, int[] base, int[] saved) {
        this.side = side;
        this.base = base;
        paint = saved != null && saved.length == base.length ? saved.clone() : new int[base.length];
        names.add("Whole dragon");
        masks.add(new BitSet());
        var body = CompiledBodies.of(dragon.getId(), dragon.speciesId());
        var model = body.model();
        var rig = body.rig();
        var skeleton = new Skeleton(rig);
        skeleton.pose().rest();
        var layout = BoneMatrices.of(skeleton);
        var pose = layout.newPalette();
        layout.compute(pose);
        Matrix4f[] transforms = new Matrix4f[rig.size()];
        for (var bone : rig.bones()) transforms[bone.index()] = pose[layout.indexOf(bone.name())];
        for (int cube = 0; cube < model.cubes(); cube++) {
            int bone = model.boneOf(cube);
            String name = bone >= 0 && bone < rig.size() ? rig.bone(bone).name() : "Membrane";
            int group = names.indexOf(name);
            if (group < 0) {
                group = names.size();
                names.add(name);
                masks.add(new BitSet());
            }
            for (int face = 0; face < 6; face++) {
                if ((model.faceMask(cube) & (1 << face)) == 0) continue;
                Vertex[] quad = new Vertex[4];
                float x0 = side, y0 = side, x1 = 0, y1 = 0;
                for (int i = 0; i < 4; i++) {
                    int corner = model.faceCorner(cube, face, i);
                    if (model.follow(corner) < 0 || model.follow(corner) >= transforms.length) break;
                    Vector3f p = ModelMath.corner(model, corner, transforms, new Vector3f());
                    float u = model.u(cube, face, i) * side, v = model.v(cube, face, i) * side;
                    quad[i] = new Vertex(p, u, v);
                    x0 = Math.min(x0, u);
                    y0 = Math.min(y0, v);
                    x1 = Math.max(x1, u);
                    y1 = Math.max(y1, v);
                }
                if (quad[3] == null) continue;
                faces.add(new Face(quad, group));
                int left = Mth.clamp(Math.round(x0), 0, side), right = Mth.clamp(Math.round(x1), 0, side);
                for (int y = Math.max(0, Math.round(y0)); y < Math.min(side, Math.round(y1)); y++)
                    masks.get(group).set(y * side + left, y * side + right);
            }
        }
        if (faces.isEmpty()) throw new IllegalStateException("Missing dragon mesh");
        for (int i = 0; i < base.length; i++) if (base[i] >>> 24 != 0) masks.get(0).set(i);
        for (BitSet mask : masks) mask.and(masks.get(0));
        resetView();
    }

    void resetView() {
        Vector3f min = new Vector3f(Float.MAX_VALUE), max = new Vector3f(-Float.MAX_VALUE);
        float u0 = side, v0 = side, u1 = 0, v1 = 0;
        for (Face face : faces) {
            if (selected != 0 && selected != face.part) continue;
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
    boolean allowed(int i) { return i >= 0 && masks.get(selected).get(i); }

    // Read the pre-stroke snapshot so overlapping stamps never compound with mouse speed.
    void soften(int index, int[] snapshot, int strength, boolean preserveEdges) {
        int center = snapshot[index] == 0 ? base[index] : snapshot[index];
        int red = center & 255, green = center >> 8 & 255, blue = center >> 16 & 255;
        int dr = 0, dg = 0, db = 0, total = 0;
        for (int y=-1; y<=1; y++) for (int x=-1; x<=1; x++) {
            if (index%side+x < 0 || index%side+x >= side) continue;
            int i = index + y*side + x;
            if (!allowed(i)) continue;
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
        if (width != w || height != h) {
            width = w;
            height = h;
            texel = new int[w*h];
            part = new int[w*h];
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
                    part[y*w+x] = selected;
                }
            }
            return;
        }
        float scale = Math.min(w, h * (selected == 0 ? 1.55f : 1f)) * .84f * zoom / span;
        var view = new Matrix4f().translation(cx,cy,0).scale(scale,-scale,scale)
            .rotateX(pitch).rotateY(yaw).translate(-center.x,-center.y,-center.z);
        Vector3f[] p = {new Vector3f(), new Vector3f(), new Vector3f(), new Vector3f()};
        for (Face f : faces) {
            if (selected != 0 && selected != f.part) continue;
            for (int i = 0; i < 4; i++) view.transformPosition(f.vertices[i].point, p[i]);
            triangle(f, p, 1, 2);
            triangle(f, p, 2, 3);
        }
    }

    private void triangle(Face f, Vector3f[] p, int j, int k) {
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
            part[index] = f.part;
        }
    }
}
