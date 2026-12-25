package local.bodaddon.client;

import java.util.Arrays;
import java.util.List;
import net.magister.bookofdragons.entity.ModEntities;
import net.magister.liberanimalium.render.CompiledBodies;
import net.minecraft.client.multiplayer.ClientLevel;

/** Exercise the actual compiled models in the client smoke world without spawning extra mobs. */
public final class DragonCanvasCheck {
    public static void check(ClientLevel level) {
        checkPalette();
        if (StudioColorPicker.toPaint(0xffac50)!=0xff50acff || StudioColorPicker.toRgb(0xff50acff)!=0xffac50)
            throw new IllegalStateException("Color picker swapped channels");
        for (var type : List.of(ModEntities.NIGHTFURY.get(), ModEntities.DEADLYNADDER.get(),
                ModEntities.SKRILL.get(), ModEntities.MONSTROUSNIGHTMARE.get(), ModEntities.GRONCKLE.get(),
                ModEntities.HIDEOUS_ZIPPLEBACK.get(), ModEntities.WHISPERING_DEATH.get(),
                ModEntities.TERRIBLE_TERROR.get(), ModEntities.HOBGOBBLER.get(), ModEntities.SPEED_STINGER.get())) {
            var dragon = type.create(level);
            int side = CompiledBodies.of(dragon.getId(), dragon.speciesId()).model().textureWidth();
            int[] base = new int[side*side];
            Arrays.fill(base, 0xffffffff);
            var canvas = new DragonCanvas(dragon,side,base,null);
            int center=inside(canvas);
            base[center]=0xff000000;
            int[] snapshot=canvas.paint.clone();
            canvas.soften(center,snapshot,100,true);
            if (canvas.paint[center]!=0) throw new IllegalStateException("Smooth crossed a strong edge");
            canvas.soften(center,snapshot,100,false);
            if (canvas.color(center)!=0xffbfbfbf) throw new IllegalStateException("Blend did not soften edge");
            base[center]=0xffdddddd;
            canvas.soften(center,snapshot,60,true);
            int softened=canvas.color(center);
            canvas.soften(center,snapshot,60,true);
            if ((softened&255)<=221 || (softened&255)>=255 || canvas.color(center)!=softened)
                throw new IllegalStateException("Smooth must apply once per stroke");
            canvas.project(320,240);
            int hit = -1;
            for (int i=0;i<canvas.texel.length;i++) if (canvas.texel[i]>=0) { hit=i; break; }
            if (hit<0) throw new IllegalStateException("Empty preview for " + type);
            canvas.selected=canvas.part[hit];
            canvas.resetView();
            canvas.project(320,240);
            if (Arrays.stream(canvas.texel).noneMatch(i -> i>=0))
                throw new IllegalStateException("Cannot isolate " + canvas.names.get(canvas.selected) + " on " + type);
            canvas.flat=true;
            canvas.project(320,240);
            if (Arrays.stream(canvas.texel).noneMatch(i -> i>=0))
                throw new IllegalStateException("Empty UV mask for " + type);
            checkSidesAndPoses(canvas, type.toString());
        }
    }

    /** A pixel with paintable skin all around it, so the amounts below come out the same on every dragon. */
    private static int inside(DragonCanvas canvas) {
        int side = canvas.side;
        next:
        for (int i = side + 1; i < side * (side - 1) - 1; i++) {
            if (i % side == 0 || i % side == side - 1) continue;
            for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) if (!canvas.allowed(i + y * side + x)) continue next;
            return i;
        }
        throw new IllegalStateException("No skin to test blending on");
    }

    /** Mirror finds the other side, every part is listed, and the poses move the model without losing it. */
    private static void checkSidesAndPoses(DragonCanvas canvas, String type) {
        if (canvas.regions < 4) throw new IllegalStateException("Only " + canvas.regions + " parts for " + type);
        var painted = new java.util.BitSet();
        for (int i = 1; i < canvas.regions; i++) painted.or(canvas.masks.get(i));
        int skin = 0, mirrored = 0;
        StringBuilder byPart = new StringBuilder();
        for (int part = 1; part < canvas.regions; part++) {
            int all = canvas.masks.get(part).cardinality();
            long found = canvas.masks.get(part).stream().filter(i -> canvas.surface.mirror(i) >= 0).count();
            byPart.append(' ').append(canvas.region(part)).append(' ').append(found * 100 / Math.max(1, all)).append('%');
        }
        for (int i = canvas.masks.get(0).nextSetBit(0); i >= 0; i = canvas.masks.get(0).nextSetBit(i + 1)) {
            if (!painted.get(i)) continue;   // colored on the texture, but no face shows it
            skin++;
            if (canvas.surface.mirror(i) >= 0) mirrored++;
        }
        if (mirrored * 10 < skin * 9) throw new IllegalStateException("Mirror found only " + mirrored + " of " + skin + " pixels on " + type);
        canvas.flat = false;
        canvas.selected = 0;
        canvas.resetView();
        canvas.project(320, 240);
        int[] rest = canvas.texel.clone();
        var poses = DragonPose.of(canvas.body);
        for (var pose : poses) {
            canvas.pose(pose);
            canvas.project(320, 240);
            if (Arrays.stream(canvas.texel).noneMatch(i -> i >= 0)) throw new IllegalStateException("Empty " + pose.name() + " pose for " + type);
            if (pose != DragonPose.REST && Arrays.equals(rest, canvas.texel))
                throw new IllegalStateException("The " + pose.name() + " pose does not move " + type);
        }
        local.bodaddon.BodAddon.LOGGER.info("Studio check: {} has {} parts, {}% mirrored ({} ), poses {}", type, canvas.regions - 1,
            mirrored * 100 / Math.max(1, skin), byPart, poses.stream().map(DragonPose::name).toList());
    }

    private static void checkPalette() {
        try {
            var file = java.nio.file.Files.createTempFile("studio-palette-", ".txt");
            try {
                var font = net.minecraft.client.Minecraft.getInstance().font;
                var picker = new StudioColorPicker(font,268,226,0xff563412,List.of(),new SavedColors(file),c -> {});
                picker.click(210,145);
                var loaded = new SavedColors(file);
                int[] chosen = {0};
                picker = new StudioColorPicker(font,268,226,0xffffffff,List.of(),loaded,c -> chosen[0]=c);
                picker.click(15,207);
                picker.click(235,170);
                if (chosen[0]!=0xff563412) throw new IllegalStateException("Saved color did not round trip");
                picker.click(210,145);
                if (new SavedColors(file).size()!=0) throw new IllegalStateException("Saved color not removed");
            } finally {
                java.nio.file.Files.deleteIfExists(file);
            }
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
