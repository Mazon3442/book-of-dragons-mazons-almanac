package local.bodaddon.client;

import static local.bodaddon.client.StudioArt.*;

import java.util.*;
import java.util.function.IntConsumer;
import com.mojang.blaze3d.platform.NativeImage;
import local.bodaddon.BodAddon;
import local.bodaddon.Safeguard;
import local.bodaddon.client.StudioArt.Plate;
import local.bodaddon.editor.DragonPaint;
import net.magister.bookofdragons.entity.base.dragon.DragonBase;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

/** Paints a dragon's skin on its own model: tools on the left, their settings above the dragon, colors and parts on the right. */
final class DragonStudio extends Screen {
    private static final int LEFT = 34, TOP = 50, PARTS = 168, PANEL_W = 117, FOOT = 18, SWATCH = 15;
    private static final int UNDO_LIMIT = 24, MESSAGE_TICKS = 80;
    private enum Tool {
        BRUSH, SHADE, FILL, REPLACE, ERASE, PICK, SELECT, SMOOTH, BLEND;
        String key() { return name().toLowerCase(Locale.ROOT); }
        /** Tools that paint along a drag, as opposed to acting once per click. */
        boolean strokes() { return this == BRUSH || this == SHADE || this == ERASE || softens(); }
        boolean softens() { return this == SMOOTH || this == BLEND; }
    }
    private record Control(int x, int y, int w, int h, String hint, Runnable click, Runnable menu) {
        boolean contains(double mx, double my) { return mx >= x && mx < x+w && my >= y && my < y+h; }
    }
    private record Slider(int x, int y, int w, int min, int max, IntConsumer set) {
        void move(double mx) { set.accept(Mth.clamp((int) Math.round(min + (mx-x-3)*(max-min)/(w-6)), min, max)); }
    }
    /** One dragon's paint, for another with the same model. Kept until the game closes. */
    private record Copied(String model, int[] paint) {}
    private static Copied copied;

    private static final List<Integer> SWATCHES = List.of(
        0xff25201e, 0xff817572, 0xffded3bd, 0xffffffff, 0xff3947bb, 0xff50acff,
        0xff5cdaee, 0xff769447, 0xffaaad42, 0xffcc7e4f, 0xffc66f94, 0xff9671ef);

    // Kept while the game runs, so the studio opens the way it was left.
    private static boolean mirror, lock = true, grid, grain;

    private final List<Control> controls = new ArrayList<>();
    private final Map<Slider, Control> sliders = new LinkedHashMap<>();
    private final Screen parent;   // not DragonEditorScreen, so the startup check does not tie painting to the whole editor
    private final DragonBase dragon;
    private final DragonCanvas canvas;
    private final List<DragonPose> poses;
    private final Deque<int[]> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private final SavedColors savedColors = new SavedColors(
        net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve("bodaddon/dragon-colors.txt"));
    private int[] original;
    private List<Integer> dragonColors = List.of();

    private Tool tool = Tool.BRUSH, previous = Tool.BRUSH;
    private int color = StudioColorPicker.toPaint(0x2f8f83), radius, strength = 60, match = 35, pose;
    private boolean lighter;

    private int right, bottom, scale, rows, scroll;
    private int mx, my, drag = -1, wait, confirm, messageTicks;
    private Slider sliding;
    private String message = "", hint = "";
    private boolean project = true, refresh = true, dirty;
    private StudioColorPicker picker;
    private int menuPart = -1, menuX, menuY;
    private DynamicTexture preview;
    private ResourceLocation image;

    /** The preview pixel a stroke last painted, the skin pixel to start the next straight line from, and what Shade already did. */
    private int strokeAt = -1, lineFrom = -1;
    private final BitSet shaded = new BitSet();
    private int[] ramp = {};
    private int twinOf = -1, twinAt = -1, twinSeen = -1;
    private int lineAt = -1, lineSeen = -1, lineOf = -1;

    DragonStudio(Screen parent, DragonBase dragon, NativeImage image, int[] saved) {
        super(Component.translatable("bodaddon.studio.title"));
        this.parent = parent;
        this.dragon = dragon;
        int side = image.getWidth();
        int[] base = new int[side*side];
        for (int i = 0; i < base.length; i++) base[i] = image.getPixelRGBA(i%side,i/side);
        canvas = new DragonCanvas(dragon,side,base,saved);
        poses = DragonPose.of(canvas.body);
        original = canvas.paint.clone();
        findColors();
    }

    @Override protected void init() {
        release();
        picker = null;
        menuPart = -1;
        drag = -1;
        right = width - PANEL_W - 6;
        bottom = height - FOOT - 2;
        rows = Math.max(1, (height - FOOT - PARTS - 20) / 13);
        scale = width <= 900 ? 2 : 1;
        preview = new DynamicTexture((right-LEFT)*scale,(bottom-TOP)*scale,false);
        image = minecraft.getTextureManager().register("dragon_studio",preview);
        project = true;
    }

    private void release() {
        if (image != null) minecraft.getTextureManager().release(image);
        image = null;
    }

    @Override public void removed() { release(); }
    @Override public boolean isPauseScreen() { return false; }

    @Override public void tick() {
        if (wait > 0 && --wait == 0) say("message.unconfirmed");
        if (confirm > 0) confirm--;
        if (messageTicks > 0 && --messageTicks == 0) message = "";
    }

    private void say(String key, Object... args) {
        message = text(key,args);
        messageTicks = MESSAGE_TICKS;
    }

    @Override public void onClose() {
        if (wait > 0) return;
        if (dirty && confirm == 0) {
            confirm = MESSAGE_TICKS;
            say("message.discard");
            return;
        }
        minecraft.setScreen(dragon.isRemoved() ? null : parent);
    }

    // --- Saving, copying, undoing

    private void save() {
        if (!Safeguard.isOn(Safeguard.Feature.PAINTING)) {
            say("message.off");
            return;
        }
        if (dragon.isRemoved() || dragon.distanceToSqr(minecraft.player) > 256 || !minecraft.player.isCreative()) {
            say("message.cannot_save");
            return;
        }
        wait = 120;
        say("message.saving");
        messageTicks = 0;   // stays until the server answers
        DragonPaint.send(dragon.getUUID(), canvas.paint);
    }

    void saved(UUID id, int[] pixels) {
        if (wait > 0 && dragon.getUUID().equals(id) && Arrays.equals(canvas.paint,
                pixels.length == 0 ? new int[canvas.paint.length] : pixels)) {
            wait = 0;
            original = canvas.paint.clone();
            dirty = false;
            findColors();
            say("message.saved");
        }
    }

    private void copyPaint() {
        if (Arrays.stream(canvas.paint).allMatch(p -> p == 0)) {
            say("message.nothing_to_copy");
            return;
        }
        copied = new Copied(canvas.body.modelKey(),canvas.paint.clone());
        say("message.copied");
    }

    private void pastePaint() {
        if (copied == null) say("message.nothing_copied");
        else if (!copied.model.equals(canvas.body.modelKey()) || copied.paint.length != canvas.paint.length) say("message.other_kind");
        else {
            begin();
            canvas.paint = copied.paint.clone();
            changed();
            findColors();
            say("message.pasted");
        }
    }

    private void begin() {
        if (undo.size() >= UNDO_LIMIT) undo.removeFirst();
        undo.addLast(canvas.paint.clone());
        redo.clear();
        shaded.clear();
        ramp = StudioColors.ramp(StudioColorPicker.toRgb(color));
    }

    private void changed() {
        dirty = !Arrays.equals(original,canvas.paint);
        refresh = true;
        message = "";
        confirm = 0;
    }

    private void history(Deque<int[]> from, Deque<int[]> to) {
        if (from.isEmpty()) return;
        to.addLast(canvas.paint);
        canvas.paint = from.removeLast();
        changed();
        findColors();
    }

    /** Sets a whole part to one color, or back to the dragon's own skin with 0. */
    private void replace(int part, int value) {
        if (value == 0 && canvas.masks.get(part).stream().allMatch(i -> canvas.paint[i] == 0)) {
            say("message.already_original");
            return;
        }
        begin();
        canvas.masks.get(part).stream().forEach(i -> canvas.paint[i] = value);
        changed();
        findColors();
        if (value == 0) say("message.restored");
    }

    private void findColors() {
        dragonColors = StudioColors.common(canvas.masks.get(0).stream()
            .map(i -> StudioColorPicker.toRgb(canvas.color(i))).toArray(), 14);
    }

    // --- Tools

    private void chooseTool(Tool next) {
        if (next == Tool.PICK && tool != Tool.PICK) previous = tool == Tool.SELECT || tool == Tool.ERASE ? Tool.BRUSH : tool;
        tool = next;
    }

    private void resizeBrush(int delta) { radius = Mth.clamp(radius+delta,0,15); }

    private static int shadeOf(int abgr, float light) {
        return 0xff000000 | Math.min(255,(int)((abgr & 255)*light))
            | Math.min(255,(int)((abgr >> 8 & 255)*light)) << 8
            | Math.min(255,(int)((abgr >> 16 & 255)*light)) << 16;
    }

    /** Paints one skin pixel with the current tool, and the one across from it while Mirror is on. */
    private void dab(int i) {
        if (!canvas.allowed(i)) return;
        put(i);
        if (!mirror) return;
        int twin = canvas.surface.mirror(i);
        if (twin != i && canvas.skin(twin)) put(twin);
    }

    private void put(int i) {
        switch (tool) {
            case SMOOTH, BLEND -> canvas.soften(i,undo.getLast(),strength,tool == Tool.SMOOTH);
            case ERASE -> canvas.paint[i] = 0;
            case SHADE -> {
                if (shaded.get(i)) return;   // once per stroke, however often the brush passes
                shaded.set(i);
                canvas.paint[i] = StudioColorPicker.toPaint(StudioColors.step(StudioColorPicker.toRgb(canvas.color(i)),lighter ? 1 : -1,ramp));
            }
            default -> {
                int hash = (i*0x45d9f3b) ^ (i/canvas.side*0x9e3779b9);
                canvas.paint[i] = grain && tool == Tool.BRUSH ? shadeOf(color,.86f + ((hash>>>16)&7)*.04f) : color;
            }
        }
    }

    private void fill(int start) {
        int target = canvas.color(start);
        BitSet seen = new BitSet();
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        queue.add(start);
        while (!queue.isEmpty()) {
            int i = queue.removeFirst();
            if (!canvas.allowed(i) || seen.get(i) || canvas.color(i) != target) continue;
            seen.set(i);
            if (i%canvas.side > 0) queue.add(i-1);
            if (i%canvas.side < canvas.side-1) queue.add(i+1);
            if (i >= canvas.side) queue.add(i-canvas.side);
            if (i < canvas.side*(canvas.side-1)) queue.add(i+canvas.side);
        }
        seen.stream().forEach(this::dab);
    }

    /** Turns the clicked color into the chosen one all over the selected part. Its lighter and darker shades follow along. */
    private void replaceColor(int uv) {
        int from = StudioColorPicker.toRgb(canvas.color(uv)), to = StudioColorPicker.toRgb(color), count = 0;
        Map<Integer,Integer> changes = new HashMap<>();
        for (int i = 0; i < canvas.paint.length; i++) {
            if (!canvas.allowed(i)) continue;
            int old = StudioColorPicker.toRgb(canvas.color(i));
            int now = changes.computeIfAbsent(old, c ->
                c == from || StudioColors.difference(c,from) < match/100f ? StudioColors.recolor(c,from,to) : c);
            if (now == old) continue;
            canvas.paint[i] = StudioColorPicker.toPaint(now);
            count++;
        }
        changed();
        findColors();
        say("message.replaced",count);
    }

    // --- Strokes, in preview pixels

    /** The preview pixel under the mouse, or -1 outside the dragon's view. */
    private int hit(double x, double y) {
        if (x < LEFT || x >= right || y < TOP || y >= bottom || canvas.texel == null) return -1;
        return (int)((y-TOP)*scale)*canvas.width + (int)((x-LEFT)*scale);
    }

    private void stroke(int to) {
        int uv = to < 0 ? -1 : canvas.texel[to];
        if (uv < 0) return;
        int from = strokeAt;
        if (from >= 0 && lock && !canvas.connected(from,to)) return;
        strokeAt = to;
        lineFrom = uv;
        if (from >= 0 && canvas.texel[from] == uv) return;
        // At low zoom a single preview pixel can cover several skin pixels. Join them within a face, but never draw a line across
        // unrelated places on the flat skin.
        if (from >= 0 && canvas.sameFace(from,to)) {
            int start = canvas.texel[from], side = canvas.side;
            int dx = uv%side - start%side, dy = uv/side - start/side, steps = Math.max(Math.abs(dx),Math.abs(dy));
            if (steps <= 8) for (int i = 1; i < steps; i++)
                canvas.brush(to,start+Math.round(dx*i/(float)steps)+side*Math.round(dy*i/(float)steps),radius,this::dab);
        }
        canvas.brush(to,uv,radius,this::dab);
    }

    private void line(double x0, double y0, double x1, double y1) {
        int steps = Math.max(1,(int)Math.ceil(Math.hypot(x1-x0,y1-y0)*scale));
        for (int i = 1; i <= steps; i++) stroke(hit(x0+(x1-x0)*i/steps,y0+(y1-y0)*i/steps));
    }

    private double screenX(int pixel) { return LEFT + (pixel%canvas.width+.5)/scale; }
    private double screenY(int pixel) { return TOP + (pixel/canvas.width+.5)/scale; }

    /** Where the next straight line starts, or -1 if that spot cannot be seen from here. */
    private int lineStart() {
        if (lineFrom < 0 || !tool.strokes() || !hasShiftDown()) return -1;
        if (lineSeen != canvas.projection || lineOf != lineFrom) {
            lineSeen = canvas.projection;
            lineOf = lineFrom;
            lineAt = canvas.find(lineFrom);
        }
        return lineAt;
    }

    // --- View

    private void view(boolean flat) {
        canvas.flat = flat;
        canvas.resetView();
        project = true;
    }

    private void select(int part) {
        canvas.selected = part;
        canvas.resetView();
        if (part > 0 && part < canvas.regions) scroll = Mth.clamp(scroll,Math.max(0,part-rows+1),part);
        project = true;
    }

    private void showAll() {
        Arrays.fill(canvas.hidden,false);
        select(0);
    }

    private void toggleHidden(int part) {
        canvas.hidden[part] = !canvas.hidden[part];
        canvas.visibilityChanged();
        project = true;
    }

    private void nextPose() {
        int next = (pose+1) % poses.size();
        try {
            canvas.pose(poses.get(next));
            pose = next;
        } catch (RuntimeException ex) {
            // The rest pose needs no animation, so there is always one that works.
            BodAddon.LOGGER.warn("Cannot show the {} pose",poses.get(next).name(),ex);
            canvas.pose(DragonPose.REST);
            pose = 0;
            say("message.no_pose");
        }
        project = true;
    }

    private void updateImage() {
        if (project) {
            canvas.project(preview.getPixels().getWidth(),preview.getPixels().getHeight());
            refresh = true;
            project = false;
        }
        if (!refresh) return;
        NativeImage pixels = preview.getPixels();
        boolean lines = grid && gridFits();
        int w = canvas.width;
        for (int i = 0; i < canvas.texel.length; i++) {
            int uv = canvas.texel[i];
            float light = canvas.light[i];
            if (lines && uv >= 0 && ((i+1)%w != 0 && canvas.texel[i+1] != uv || i+w < canvas.texel.length && canvas.texel[i+w] != uv))
                light *= .8f;
            pixels.setPixelRGBA(i%w,i/w,uv < 0 ? 0 : shadeOf(canvas.color(uv),light));
        }
        preview.upload();
        refresh = false;
    }

    private boolean gridFits() { return canvas.pixelSize() >= 4; }

    private void toggleGrid() {
        grid = !grid;
        refresh = true;
        if (grid && !gridFits()) say("message.zoom_for_grid");
    }

    // --- Drawing

    private Control control(int x, int y, int w, int h, String key, Runnable click, Runnable menu) {
        Control c = new Control(x,y,w,h,key,click,menu);
        controls.add(c);
        if (c.contains(mx,my) && menuPart < 0) hint = text("hint."+key);
        return c;
    }

    private boolean over(Control c) { return picker == null && menuPart < 0 && c.contains(mx,my); }

    /** A button with an icon, a label, or both. {@code label} may be empty. */
    private int button(GuiGraphics g, int x, int y, int w, int h, String icon, int iconW, int iconH, String label, boolean on,
            boolean enabled, String key, Runnable click) {
        Control c = control(x,y,w,h,key,click,null);
        plate(g,x,y,w,h,on ? Plate.ON : over(c) && enabled ? Plate.HOVER : Plate.NORMAL);
        int ink = on ? INK : enabled ? BONE : OFF;
        int content = (iconW > 0 ? iconW : 0) + (iconW > 0 && !label.isEmpty() ? 4 : 0) + font.width(label);
        int at = x+(w-content)/2;
        if (iconW > 0) {
            icon(g,icon,at,y+(h-iconH)/2,iconW,iconH,ink);
            at += iconW+4;
        }
        if (!label.isEmpty()) g.drawString(font,label,at,y+(h-7)/2,ink,false);
        return x+w;
    }

    private String fit(String s, int w) {
        return font.width(s) <= w ? s : font.plainSubstrByWidth(s,Math.max(0,w-font.width("...")))+"...";
    }

    @Override public void render(GuiGraphics g, int x, int y, float partial) {
        mx = x;
        my = y;
        controls.clear();
        sliders.clear();
        hint = "";
        updateImage();
        g.fill(0,0,width,height,BACK);
        topBar(g);
        toolRail(g);
        settings(g);
        dragonView(g);
        colors(g);
        parts(g);
        footer(g);
        if (menuPart >= 0) menu(g);
        if (picker != null) picker.render(g,width,height,x,y,partial);
    }

    private void topBar(GuiGraphics g) {
        g.fill(0,0,width,25,EDGE);
        g.fill(0,0,width,24,RIM);
        g.fill(0,0,width,23,PANEL);
        String back = text("back"), save = text("save");
        Control c = new Control(5,4,font.width(back)+18,16,"",this::onClose,null);
        controls.add(c);
        plate(g,5,4,c.w,16,over(c) ? Plate.HOVER : Plate.NORMAL);
        g.drawString(font,back,14,8,BONE,false);
        int at = width-62;
        Control s = control(at,4,57,16,"save",this::save,null);
        plate(g,at,4,57,16,over(s) ? Plate.CLOTH_HOVER : Plate.CLOTH);
        g.drawString(font,save,at+(57-font.width(save))/2,8,BONE,false);
        at -= 104;
        button(g,at,4,20,16,"undo",9,8,"",false,!undo.isEmpty(),"undo",()->history(undo,redo));
        button(g,at+22,4,20,16,"redo",9,8,"",false,!redo.isEmpty(),"redo",()->history(redo,undo));
        button(g,at+52,4,20,16,"copy",9,8,"",false,true,"copy",this::copyPaint);
        button(g,at+74,4,20,16,"paste",9,8,"",false,copied != null,"paste",this::pastePaint);
        int from = c.x+c.w+9;
        String name = fit(dragon.getName().getString(),Math.max(0,(at-from)/2));
        String status = !message.isEmpty() ? message : dirty ? text("message.unsaved") : "";
        if (font.width(name)+8+font.width(status) > at-from-6) name = "";   // a message matters more than the name
        g.drawString(font,name,from,8,BONE,false);
        if (!name.isEmpty()) from += font.width(name)+8;
        g.drawString(font,fit(status,at-from-6),from,8,message.isEmpty() ? MUTED : BONE,false);
    }

    private void toolRail(GuiGraphics g) {
        int end = height-FOOT;
        panel(g,3,28,28,end-28);
        int step = Mth.clamp((end-28-20)/Tool.values().length,15,24), y = 32;
        for (Tool t : Tool.values()) {
            if (t == Tool.PICK || t == Tool.SMOOTH) {
                g.fill(8,y+1,26,y+2,LINE);
                y += 5;
            }
            button(g,6,y,22,step-2,t.key(),11,11,"",tool == t,true,t.key(),()->chooseTool(t));
            y += step;
        }
    }

    private int slider(GuiGraphics g, int x, int w, boolean labelled, String key, int value, int min, int max, String shown, IntConsumer set) {
        if (labelled) {
            String label = text(key);
            g.drawString(font,label,x,34,MUTED,false);
            x += font.width(label)+5;
        }
        Control c = control(x,30,w,16,key,()->{},null);
        Slider s = new Slider(x,30,w,min,max,set);
        sliders.put(s,c);
        int knob = x+(w-7)*(value-min)/Math.max(1,max-min);
        well(g,x,35,w,6,WELL);
        g.fill(x+1,36,knob+1,40,BONE);
        plate(g,knob,32,7,12,Plate.ON);
        g.drawString(font,shown,x+w+3,34,BONE,false);
        return x+w+3+font.width(text("percent",100))+5;
    }

    private void settings(GuiGraphics g) {
        panel(g,LEFT-1,28,right-LEFT+2,20);
        record Toggle(String key, int w, int h, boolean on, Runnable flip) {}
        List<Toggle> toggles = new ArrayList<>();
        if (tool == Tool.SHADE) toggles.add(new Toggle(lighter ? "lighter" : "darker",7,7,false,()->lighter = !lighter));
        if (tool.strokes() || tool == Tool.FILL) toggles.add(new Toggle("mirror",9,7,mirror,()->mirror = !mirror));
        if (tool.strokes()) toggles.add(new Toggle("lock",7,7,lock,()->lock = !lock));
        toggles.add(new Toggle("grid",9,7,grid,this::toggleGrid));
        if (tool == Tool.BRUSH) toggles.add(new Toggle("grain",9,7,grain,()->grain = !grain));

        // In a small window, show less text: first no labels on the switches, then no name for the tool or the sliders.
        boolean twoSliders = tool.softens();
        int room = right-LEFT-10, wide = 0, slim = 0;
        for (Toggle t : toggles) {
            wide += font.width(text(t.key))+t.w+13;
            slim += t.w+11;
        }
        int sliderW = twoSliders ? 44 : 60;
        int sliderSpace = (tool.strokes() ? sliderW+font.width(text("size"))+45 : 0)
            + (twoSliders ? sliderW+font.width(text("strength"))+45 : 0)
            + (tool == Tool.REPLACE ? sliderW+font.width(text("match"))+45 : 0);
        String name = text("tool."+tool.key());
        boolean labels = sliderSpace+wide <= room;
        boolean named = sliderSpace+(labels ? wide : slim)+font.width(name)+10 <= room;
        int at = LEFT+6;
        if (named) {
            g.drawString(font,name,at,34,BONE,false);
            at += font.width(name)+10;
        }
        boolean sliderNames = labels || sliderSpace+slim <= room;
        if (!sliderNames) sliderW = Math.max(18,Math.min(sliderW,(room-slim)/(twoSliders ? 2 : 1)-font.width(text("percent",100))-9));
        if (tool.strokes()) at = slider(g,at,sliderW,sliderNames,"size",radius,0,15,text("size_value",radius*2+1),v->radius = v);
        if (twoSliders) at = slider(g,at,sliderW,sliderNames,"strength",strength,1,100,text("percent",strength),v->strength = v);
        if (tool == Tool.REPLACE) at = slider(g,at,sliderW,sliderNames,"match",match,0,100,text("percent",match),v->match = v);
        for (Toggle t : toggles) {
            String label = labels ? text(t.key) : "";
            at = button(g,at,30,labels ? font.width(label)+t.w+11 : t.w+9,16,t.key,t.w,t.h,label,t.on,true,t.key,t.flip)+2;
        }
    }

    private void dragonView(GuiGraphics g) {
        g.fill(LEFT-1,TOP-1,right+1,bottom+1,EDGE);
        g.fillGradient(LEFT,TOP,right,bottom,0xff4a4b4e,0xff303134);   // neutral grey, so it does not tint how colors look
        g.blit(image,LEFT,TOP,right-LEFT,bottom-TOP,0,0,canvas.width,canvas.height,canvas.width,canvas.height);
        String d3 = text("view_3d"), flat = text("view_flat");
        int w2 = font.width(flat)+10, w1 = Math.max(24,font.width(d3)+10);
        button(g,right-w1-w2-6,TOP+4,w1,16,"",0,0,d3,!canvas.flat,true,"view_3d",()->view(false));
        button(g,right-w2-4,TOP+4,w2,16,"",0,0,flat,canvas.flat,true,"view_flat",()->view(true));
        String fit = text("fit");
        int w3 = font.width(fit)+10;
        button(g,right-w3-4,bottom-20,w3,16,"",0,0,fit,false,true,"fit",()->{ canvas.resetView(); project = true; });
        if (poses.size() > 1 && !canvas.flat) {
            String label = text("pose",text(poses.get(pose).key()));
            button(g,LEFT+4,bottom-20,font.width(label)+10,16,"",0,0,label,pose != 0,true,"pose",this::nextPose);
        }
        if (picker != null || menuPart >= 0) return;
        int hit = overButton() ? -1 : hit(mx,my), uv = hit < 0 ? -1 : canvas.texel[hit];
        if (uv < 0) {
            if (canvas.selected > 0) tag(g,LEFT+4,TOP+4,label(canvas.selected));
            return;
        }
        boolean picking = tool == Tool.PICK || hasAltDown();
        tag(g,LEFT+4,TOP+4,label(tool == Tool.SELECT && hasShiftDown() || canvas.flat ? canvas.bone[hit] : canvas.part[hit]));
        g.enableScissor(LEFT,TOP,right,bottom);
        int start = picking ? -1 : lineStart();
        if (start >= 0) {
            double x0 = screenX(start), y0 = screenY(start), away = Math.hypot(mx-x0,my-y0);
            for (double i = 0; i < away; i += 3) {
                int px = (int)(x0+(mx-x0)*i/away), py = (int)(y0+(my-y0)*i/away);
                g.fill(px,py,px+1,py+1,0xffffffff);
            }
        }
        int reach = tool.strokes() && !picking ? Math.max(2,Math.round((radius+.5f)*canvas.pixelSize()/scale)) : 2;
        cursor(g,mx,my,reach,false);
        if (mirror && !picking && (tool.strokes() || tool == Tool.FILL)) {
            int twin = twin(uv);
            if (twin >= 0 && Math.hypot(screenX(twin)-mx,screenY(twin)-my) > 3) {
                int tx = (int)screenX(twin), ty = (int)screenY(twin);
                cursor(g,tx,ty,reach,true);
            }
        }
        g.disableScissor();
        if (picking) {
            int sample = StudioColorPicker.toRgb(canvas.color(uv));
            String hex = String.format("#%06X",sample);
            int w = font.width(hex)+20, sx = Math.min(right-w-1,mx+6), sy = Math.max(TOP+1,my-20);
            well(g,sx,sy,w,15,WELL);
            g.fill(sx+2,sy+2,sx+13,sy+13,0xff000000|sample);
            g.drawString(font,hex,sx+16,sy+4,BONE,false);
        }
    }

    private boolean overButton() {
        for (Control c : controls) if (c.contains(mx,my)) return true;
        return false;
    }

    /** The preview pixel that shows the other side's copy of a skin pixel, remembered until the mouse or the view moves. */
    private int twin(int uv) {
        if (twinOf != uv || twinSeen != canvas.projection) {
            twinOf = uv;
            twinSeen = canvas.projection;
            int other = canvas.surface.mirror(uv);
            twinAt = other < 0 || other == uv ? -1 : canvas.find(other);
        }
        return twinAt;
    }

    private void tag(GuiGraphics g, int x, int y, String s) {
        g.fill(x,y,x+font.width(s)+8,y+13,EDGE);
        g.drawString(font,s,x+4,y+3,BONE,false);
    }

    /** A square outline in white and black, so it shows on any color. The mirrored one is dotted. */
    private static void cursor(GuiGraphics g, int x, int y, int r, boolean dotted) {
        if (!dotted) {
            g.renderOutline(x-r-1,y-r-1,2*r+3,2*r+3,EDGE);
            g.renderOutline(x-r,y-r,2*r+1,2*r+1,0xffffffff);
            return;
        }
        for (int i = -r; i <= r; i++) {
            int ink = (i+r)%2 == 0 ? 0xffffffff : EDGE;
            g.fill(x+i,y-r,x+i+1,y-r+1,ink);
            g.fill(x+i,y+r,x+i+1,y+r+1,ink);
            g.fill(x-r,y+i,x-r+1,y+i+1,ink);
            g.fill(x+r,y+i,x+r+1,y+i+1,ink);
        }
    }

    private String label(int part) {
        DragonRegion region = canvas.region(part);
        return region != null ? text(region.key()) : canvas.names.get(part).replace('_',' ');
    }

    private void swatch(GuiGraphics g, int x, int y, int h, int paint, String key) {
        well(g,x,y,SWATCH,h,0xff000000|StudioColorPicker.toRgb(paint));
        Control c = control(x,y,SWATCH,h,key,()->color = paint,null);
        if (paint == color || over(c)) g.renderOutline(x,y,SWATCH,h,paint == color ? BONE : MUTED);
    }

    private void colors(GuiGraphics g) {
        int x = right+3, rgb = StudioColorPicker.toRgb(color);
        panel(g,x,28,PANEL_W,138);
        Control edit = control(x+5,33,PANEL_W-10,26,"color",this::openPicker,null);
        well(g,x+5,33,32,26,0xff000000|rgb);
        g.drawString(font,String.format("#%06X",rgb),x+43,35,BONE,false);
        g.drawString(font,fit(text("edit_color"),PANEL_W-48),x+43,48,over(edit) ? BONE : MUTED,false);
        g.drawString(font,text("shades"),x+6,65,MUTED,false);
        int[] shades = StudioColors.ramp(rgb);
        for (int i = 0; i < shades.length; i++) swatch(g,x+6+i*SWATCH,75,15,StudioColorPicker.toPaint(shades[i]),"shades");
        g.drawString(font,fit(text("on_dragon"),PANEL_W-12),x+6,96,MUTED,false);
        for (int i = 0; i < dragonColors.size(); i++)
            swatch(g,x+6+i%7*SWATCH,106+i/7*13,13,StudioColorPicker.toPaint(dragonColors.get(i)),"on_dragon");
        g.drawString(font,text("saved_colors"),x+6,137,MUTED,false);
        for (int i = 0; i < 7; i++)
            swatch(g,x+6+i*SWATCH,147,13,i < savedColors.size() ? StudioColorPicker.toPaint(savedColors.get(i))
                : SWATCHES.get(i-savedColors.size()),"saved");
    }

    private void parts(GuiGraphics g) {
        int x = right+3, y = PARTS;
        panel(g,x,y,PANEL_W,height-FOOT-y);
        g.drawString(font,text("parts"),x+6,y+6,BONE,false);
        String all = text("show_all");
        Control c = control(x+PANEL_W-font.width(all)-9,y+3,font.width(all)+6,12,"show_all",this::showAll,null);
        g.drawString(font,all,x+PANEL_W-font.width(all)-6,y+6,over(c) ? BONE : MUTED,false);
        scroll = Mth.clamp(scroll,0,Math.max(0,canvas.regions-rows));
        for (int i = 0; i < rows && i+scroll < canvas.regions; i++) {
            int part = i+scroll, sy = y+17+i*13;
            boolean on = canvas.selected == part;
            // The eye comes first so a click on it does not also select the part.
            if (part > 0) {
                Control eye = control(x+PANEL_W-19,sy,15,13,"eye",()->toggleHidden(part),null);
                if (over(eye)) g.fill(eye.x,sy,eye.x+15,sy+13,0xff3b4250);
            }
            Control row = control(x+4,sy,PANEL_W-(part > 0 ? 23 : 8),13,"part",()->select(part),()->{
                menuPart = part;
                menuX = mx;
                menuY = my;
            });
            if (on) g.fill(x+4,sy,x+PANEL_W-4,sy+13,BONE);
            else if (over(row)) g.fill(x+4,sy,row.x+row.w,sy+13,0xff3b4250);
            boolean hidden = canvas.hidden[part];
            int ink = on ? INK : hidden ? OFF : BONE;
            g.drawString(font,fit(label(part),PANEL_W-30),x+8,sy+3,ink,false);
            if (part > 0) icon(g,hidden ? "eye_off" : "eye",x+PANEL_W-16,sy+4,9,5,ink);
        }
        if (canvas.regions > rows) {
            int track = rows*13, from = track*scroll/canvas.regions, to = track*(scroll+rows)/canvas.regions;
            g.fill(x+PANEL_W-3,y+17+from,x+PANEL_W-2,y+17+to,MUTED);
        }
    }

    private void footer(GuiGraphics g) {
        int x = 6, y = height-12;
        if (!hint.isEmpty()) {
            g.drawString(font,fit(hint,width-12),x,y,BONE,false);
            return;
        }
        for (String key : List.of("rotate","pan","zoom","line","pick")) {
            String[] pair = text("key."+key).split("\\|",2);
            String what = pair.length > 1 ? pair[1] : "";
            if (x+font.width(pair[0])+4+font.width(what) > width-6) break;
            g.drawString(font,pair[0],x,y,BONE,false);
            x += font.width(pair[0])+4;
            g.drawString(font,what,x,y,MUTED,false);
            x += font.width(what)+14;
        }
    }

    /** What can be done to a whole part at once, next to where it was right-clicked. */
    private void menu(GuiGraphics g) {
        int part = menuPart, w = 0;
        String[] keys = {"menu.fill","menu.white","menu.restore"};
        Runnable[] actions = {()->replace(part,color),()->replace(part,0xffffffff),()->replace(part,0)};
        for (String key : keys) w = Math.max(w,font.width(text(key))+14);
        int h = keys.length*14+4, x = Math.min(menuX,width-w-2), y = Math.min(menuY,height-h-2);
        g.pose().pushPose();
        g.pose().translate(0,0,200);
        panel(g,x,y,w,h);
        controls.clear();
        for (int i = 0; i < keys.length; i++) {
            int sy = y+2+i*14, action = i;
            Control c = new Control(x+2,sy,w-4,14,"",()->{ menuPart = -1; actions[action].run(); },null);
            controls.add(c);
            boolean over = c.contains(mx,my);
            if (over) g.fill(x+2,sy,x+w-2,sy+14,BONE);
            g.drawString(font,text(keys[i]),x+7,sy+3,over ? INK : BONE,false);
        }
        g.pose().popPose();
    }

    private void openPicker() {
        drag = -1;
        picker = new StudioColorPicker(font,width,height,color,SWATCHES,savedColors,chosen -> {
            color = chosen;
            picker = null;
        });
    }

    // --- Input

    @Override public boolean mouseClicked(double x, double y, int button) {
        mx = (int)x;
        my = (int)y;
        if (wait > 0) return true;
        if (picker != null) {
            if (button == 0) picker.click(x,y);
            return true;
        }
        boolean menuOpen = menuPart >= 0;
        for (var entry : sliders.entrySet()) if (button == 0 && !menuOpen && entry.getValue().contains(x,y)) {
            sliding = entry.getKey();
            drag = 3;
            sliding.move(x);
            return true;
        }
        for (Control c : List.copyOf(controls)) if (c.contains(x,y)) {
            Runnable action = button == 0 ? c.click : button == 1 ? c.menu : null;
            if (action != null) action.run();
            return true;
        }
        if (menuOpen) {
            menuPart = -1;
            return true;
        }
        int pixel = hit(x,y);
        if (pixel < 0) return false;
        if (button == 1 || button == 2) { drag = button; return true; }
        if (button != 0) return false;
        int uv = canvas.texel[pixel];
        if (uv < 0) return true;
        if (tool == Tool.PICK || hasAltDown()) {
            color = canvas.color(uv) | 0xff000000;
            if (tool == Tool.PICK) tool = previous;
        } else if (tool == Tool.SELECT) {
            if (canvas.flat) {
                for (int i = 1; i < canvas.names.size(); i++)
                    if ((canvas.region(i) == null) == hasShiftDown() && canvas.masks.get(i).get(uv)) { select(i); break; }
            } else select(hasShiftDown() ? canvas.bone[pixel] : canvas.part[pixel]);
        } else if (tool == Tool.FILL && hasShiftDown()) replace(canvas.selected,color);
        else {
            int from = lineStart();
            begin();
            if (tool == Tool.FILL) {
                fill(uv);
                changed();
            } else if (tool == Tool.REPLACE) replaceColor(uv);
            else {
                drag = 0;
                strokeAt = -1;
                if (from >= 0) {
                    boolean locked = lock;
                    lock = false;   // a straight line is meant to cross whatever lies between its two ends
                    line(screenX(from),screenY(from),x,y);
                    lock = locked;
                }
                stroke(pixel);
                changed();
            }
        }
        return true;
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (picker != null) { picker.move(x,y); return true; }
        if (drag == 3) sliding.move(x);
        else if (drag == 2 || drag == 1 && canvas.flat) {
            canvas.panX += dx*scale;
            canvas.panY += dy*scale;
            project = true;
        } else if (drag == 1) {
            canvas.yaw += dx*.015f;
            canvas.pitch += dy*.015f;
            project = true;
        } else if (drag == 0) {
            line(x-dx,y-dy,x,y);
            changed();
        }
        return drag >= 0;
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (picker != null) picker.release();
        if (drag == 0) findColors();
        drag = -1;
        return true;
    }

    @Override public boolean mouseScrolled(double x, double y, double sx, double sy) {
        if (picker != null || menuPart >= 0) return true;
        if (x >= right+3 && y >= PARTS) scroll -= (int)Math.signum(sy);
        else if (hit(x,y) >= 0 && drag != 0) {
            float next = Mth.clamp(canvas.zoom*(float)Math.pow(1.2,sy),.2f,64);
            canvas.panX += ((float)(x-LEFT)*scale-canvas.width*.5f-canvas.panX)*(1-next/canvas.zoom);
            canvas.panY += ((float)(y-TOP)*scale-canvas.height*.5f-canvas.panY)*(1-next/canvas.zoom);
            canvas.zoom = next;
            project = true;
        }
        return true;
    }

    @Override public boolean charTyped(char c, int mods) {
        if (picker == null) return super.charTyped(c,mods);
        picker.typed(c,mods);
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (wait > 0 || drag == 0) return true;
        if (picker != null) { picker.key(key,scan,mods); return true; }
        if (menuPart >= 0) {
            menuPart = -1;
            return true;
        }
        if (hasControlDown()) {
            switch (key) {
                case GLFW.GLFW_KEY_Z -> history(undo,redo);
                case GLFW.GLFW_KEY_Y -> history(redo,undo);
                case GLFW.GLFW_KEY_S -> save();
                case GLFW.GLFW_KEY_C -> minecraft.keyboardHandler.setClipboard(String.format("#%06X",StudioColorPicker.toRgb(color)));
                case GLFW.GLFW_KEY_V -> {
                    String hex = minecraft.keyboardHandler.getClipboard().trim().replaceFirst("^#","");
                    if (hex.matches("[0-9a-fA-F]{6}")) color = StudioColorPicker.toPaint(Integer.parseInt(hex,16));
                }
                default -> { return super.keyPressed(key,scan,mods); }
            }
            return true;
        }
        switch (key) {
            case GLFW.GLFW_KEY_LEFT_BRACKET -> resizeBrush(-1);
            case GLFW.GLFW_KEY_RIGHT_BRACKET -> resizeBrush(1);
            case GLFW.GLFW_KEY_B -> chooseTool(Tool.BRUSH);
            case GLFW.GLFW_KEY_S -> chooseTool(Tool.SHADE);
            case GLFW.GLFW_KEY_G -> chooseTool(Tool.FILL);
            case GLFW.GLFW_KEY_R -> chooseTool(Tool.REPLACE);
            case GLFW.GLFW_KEY_E -> chooseTool(Tool.ERASE);
            case GLFW.GLFW_KEY_I -> chooseTool(Tool.PICK);
            case GLFW.GLFW_KEY_V -> chooseTool(Tool.SELECT);
            case GLFW.GLFW_KEY_X -> lighter = !lighter;
            case GLFW.GLFW_KEY_M -> mirror = !mirror;
            case GLFW.GLFW_KEY_L -> lock = !lock;
            case GLFW.GLFW_KEY_H -> toggleGrid();
            default -> { return super.keyPressed(key,scan,mods); }
        }
        return true;
    }
}
