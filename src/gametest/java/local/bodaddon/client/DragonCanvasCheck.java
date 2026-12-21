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
            int center=side+1;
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
        }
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
