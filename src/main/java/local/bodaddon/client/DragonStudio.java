package local.bodaddon.client;

import java.util.*;
import com.mojang.blaze3d.platform.NativeImage;
import local.bodaddon.Safeguard;
import local.bodaddon.editor.DragonPaint;
import net.magister.bookofdragons.entity.base.dragon.DragonBase;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

final class DragonStudio extends Screen {
    private static final int INK = 0xffeee4d1, MUTED = 0xffaaaeb6, GOLD = 0xffffb057;
    private static final int LEFT = 80, TOP = 26, FOOT = 17;
    private enum Tool { Paint, Texture, Bucket, Erase, Eyedropper, Select, Smooth, Blend }
    private record Control(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) { return mx >= x && mx < x+w && my >= y && my < y+h; }
    }
    private final List<Control> controls = new ArrayList<>();
    private static final List<Integer> SWATCHES = List.of(
        0xff25201e, 0xff817572, 0xffded3bd, 0xffffffff, 0xff3947bb, 0xff50acff,
        0xff5cdaee, 0xff769447, 0xffaaad42, 0xffcc7e4f, 0xffc66f94, 0xff9671ef);
    private final Screen parent;   // not DragonEditorScreen, so the startup check does not tie painting to the whole editor
    private final DragonBase dragon;
    private final DragonCanvas canvas;
    private final Deque<int[]> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private int[] original;
    private Tool tool = Tool.Paint;
    private int color = 0xff50acff, radius, scroll, right, rows, scale;
    private int mx, my, drag = -1, strength = 60, wait, confirm;
    private StudioColorPicker picker;
    private final SavedColors savedColors = new SavedColors(
        net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve("bodaddon/dragon-colors.txt"));
    private Tool previous = Tool.Paint;
    private boolean project = true, refresh = true, dirty;
    private DynamicTexture preview;
    private ResourceLocation image;
    private String message = "";

    DragonStudio(Screen parent, DragonBase dragon, NativeImage image, int[] saved) {
        super(Component.literal("Dragon Studio"));
        this.parent = parent;
        this.dragon = dragon;
        int side = image.getWidth();
        int[] base = new int[side*side];
        for (int i = 0; i < base.length; i++) base[i] = image.getPixelRGBA(i%side,i/side);
        canvas = new DragonCanvas(dragon,side,base,saved);
        original = canvas.paint.clone();
    }

    @Override protected void init() {
        release();
        picker = null;
        drag = -1;
        right = width - Mth.clamp(width/5,86,138);
        rows = (height-FOOT-116)/14;
        scale = width <= 900 ? 2 : 1;
        preview = new DynamicTexture((right-LEFT)*scale,(height-TOP-FOOT)*scale,false);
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
        if (wait > 0 && --wait == 0) message = "Save unconfirmed. Check your distance.";
        if (confirm > 0 && --confirm == 0) message = "";
    }

    @Override public void onClose() {
        if (wait > 0) return;
        if (dirty && confirm == 0) {
            confirm = 60;
            message = "Unsaved paint. Press Back again to discard.";
            return;
        }
        minecraft.setScreen(dragon.isRemoved() ? null : parent);
    }

    private void save() {
        if (!Safeguard.isOn(Safeguard.Feature.PAINTING)) {
            message = "Painting is turned off. Details are in the log.";
            return;
        }
        if (dragon.isRemoved() || dragon.distanceToSqr(minecraft.player) > 256 || !minecraft.player.isCreative()) {
            message = "Creative mode and a dragon within 16 blocks required.";
            return;
        }
        wait = 120;
        message = "Saving...";
        DragonPaint.send(dragon.getUUID(), canvas.paint);
    }

    void saved(UUID id, int[] pixels) {
        if (wait > 0 && dragon.getUUID().equals(id) && Arrays.equals(canvas.paint,
                pixels.length == 0 ? new int[canvas.paint.length] : pixels)) {
            wait = 0;
            original = canvas.paint.clone();
            dirty = false;
            message = "Saved to dragon";
        }
    }

    private static int shade(int abgr, float light) {
        return 0xff000000 | Math.min(255,(int)((abgr & 255)*light))
            | Math.min(255,(int)((abgr >> 8 & 255)*light)) << 8
            | Math.min(255,(int)((abgr >> 16 & 255)*light)) << 16;
    }

    private void updateImage() {
        if (project) {
            canvas.project(preview.getPixels().getWidth(),preview.getPixels().getHeight());
            refresh = true;
            project = false;
        }
        if (!refresh) return;
        NativeImage pixels = preview.getPixels();
        for (int i = 0; i < canvas.texel.length; i++) {
            int uv = canvas.texel[i];
            pixels.setPixelRGBA(i%canvas.width, i/canvas.width, uv < 0 ? 0 : shade(canvas.color(uv),canvas.light[i]));
        }
        preview.upload();
        refresh = false;
    }

    private void button(GuiGraphics g, int x, int y, int w, int h, String label, boolean active, Runnable action) {
        Control c = new Control(x,y,w,h,action);
        controls.add(c);
        boolean hover = c.contains(mx,my);
        g.fill(x,y,x+w,y+h,active ? 0xff684328 : hover ? 0xff454954 : 0xff30343d);
        if (active || hover) g.fill(x,y,x+2,y+h,GOLD);
        String text = font.plainSubstrByWidth(label,w-5);
        g.drawString(font,text,x+(w-font.width(text))/2,y+(h-7)/2,active ? GOLD : INK,false);
    }

    private void select(int group) {
        canvas.selected = group;
        canvas.resetView();
        scroll = Mth.clamp(group-rows/2,0,Math.max(0,canvas.names.size()-rows));
        project = true;
    }

    @Override public void render(GuiGraphics g, int x, int y, float partial) {
        mx = x;
        my = y;
        controls.clear();
        updateImage();
        g.fill(0,0,width,height,0xff1c1f26);
        g.fillGradient(LEFT,TOP,right,height-FOOT,0xff39404a,0xff272d36);
        for (int i = LEFT+12; i < right; i += 16) for (int j = TOP+10; j < height-FOOT; j += 16)
            g.fill(i,j,i+1,j+1,0xff4a515b);
        g.blit(image,LEFT,TOP,right-LEFT,height-FOOT-TOP,0,0,canvas.width,canvas.height,canvas.width,canvas.height);
        g.fill(0,TOP-1,width,TOP,0xff68523c);
        g.drawString(font,"DRAGON STUDIO",7,9,GOLD,false);
        button(g,95,5,36,16,"Undo",false,()->history(undo,redo));
        button(g,134,5,36,16,"Redo",false,()->history(redo,undo));
        button(g,173,5,43,16,"Fit",false,()->{ canvas.resetView(); project=true; });
        if (width > 410) g.drawString(font,font.plainSubstrByWidth(dragon.getName().getString(),width-330),226,9,MUTED,false);
        button(g,width-98,5,49,16,dirty ? "Save *" : "Save",dirty,this::save);
        button(g,width-46,5,41,16,"Back",false,this::onClose);
        for (Tool t : Tool.values())
            button(g,5,30+t.ordinal()*15,70,14,t.name(),tool==t,()->chooseTool(t));
        button(g,5,153,14,15,"-",false,()->resizeBrush(-1));
        button(g,61,153,14,15,"+",false,()->resizeBrush(1));
        g.drawCenteredString(font,(radius*2+1)+" px",40,157,INK);
        if (filtering()) {
            g.fill(5,171,75,185,0xff30343d);
            g.fill(5,171,5+strength*70/100,185,0xff81532e);
            g.drawCenteredString(font,"Mix "+strength+"%",40,174,INK);
        } else g.drawCenteredString(font,"Brush size",40,175,MUTED);
        button(g,5,189,70,15,"Color...",picker!=null,this::openPicker);
        int rgb = StudioColorPicker.toRgb(color);
        g.fill(5,205,75,219,0xff000000 | rgb);
        g.drawCenteredString(font,String.format("#%06X",rgb),40,208,0xffffffff);
        controls.add(new Control(5,205,70,14,this::openPicker));
        int w = width-right-10;
        button(g,right+5,31,w/2-1,16,"3D",!canvas.flat,()->view(false));
        button(g,right+6+w/2,31,w/2-1,16,"UV",canvas.flat,()->view(true));
        g.drawString(font,"PARTS",right+6,54,GOLD,false);
        g.drawString(font,(canvas.selected+1)+"/"+canvas.names.size(),width-44,54,MUTED,false);
        int paletteRows = Math.min(3,(height-FOOT-223)/13);
        for (int i=0;i<paletteRows*4;i++) {
            int sx=6+i%4*17, sy=223+i/4*13;
            int swatch=i<savedColors.size() ? StudioColorPicker.toPaint(savedColors.get(i)) : SWATCHES.get(i-savedColors.size());
            g.fill(sx,sy,sx+16,sy+12,0xff000000 | StudioColorPicker.toRgb(swatch));
            if (swatch==color) g.renderOutline(sx,sy,16,12,INK);
            controls.add(new Control(sx,sy,16,12,()->color=swatch));
        }
        String detail = "";
        for (int i=0;i<rows && (i==0 || i+scroll<canvas.names.size());i++) {
            int index = i==0 ? 0 : i+scroll;
            String name = canvas.names.get(index).replace('_',' ');
            int sy=67+i*14;
            if (x>=right && y>=sy && y<sy+13) detail=name;
            if (font.width(name)>w-5) name=font.plainSubstrByWidth(name,w-14)+"...";
            button(g,right+5,sy,w,13,name,index==canvas.selected,()->select(index));
        }
        button(g,right+5,height-FOOT-48,w,18,"Revert all",false,this::revertAll);
        button(g,right+5,height-FOOT-26,w/2-1,18,"Clear",false,()->replace(0xffffffff));
        button(g,right+6+w/2,height-FOOT-26,w/2-1,18,"Reset",false,()->replace(0));
        int hit = hit(x,y);
        if (picker==null && hit >= 0 && canvas.texel[hit]>=0) {
            g.renderOutline(x-2,y-2,5,5,INK);
            if (tool==Tool.Eyedropper || hasAltDown()) {
                int sample=StudioColorPicker.toRgb(canvas.color(canvas.texel[hit]));
                int sx=Math.min(right-63,x+6), sy=Math.max(TOP+16,y-20);
                g.fill(sx,sy,sx+62,sy+15,0xff151820);
                g.fill(sx+2,sy+2,sx+13,sy+13,0xff000000|sample);
                g.drawString(font,String.format("#%06X",sample),sx+16,sy+4,INK,false);
            }
            String info = canvas.names.get(canvas.part[hit])+"   "+canvas.texel[hit]%canvas.side+", "+canvas.texel[hit]/canvas.side;
            g.drawString(font,font.plainSubstrByWidth(info,right-LEFT-10),LEFT+5,TOP+5,INK);
        }
        String hint = switch(tool) {
            case Smooth -> "Soften texture while keeping edges. Drag % for strength.";
            case Blend -> "Blend adjacent colors. Drag % for strength.";
            case Eyedropper -> "Click to copy skin color. Alt-click works with any tool.";
            case Select -> "Click a part to isolate it. Right-click the parts list for all.";
            case Bucket -> "Click fills connected color. Shift-click fills the selection.";
            case Texture -> "Paint with tonal variation. Right-drag rotates. Wheel zooms.";
            default -> "Right-drag rotates   /   Middle-drag pans   /   Wheel zooms";
        };
        if (x>=right && y>=height-FOOT-48 && y<height-FOOT-30)
            detail="Restore the entire dragon's original skin. Save to keep it.";
        if (x>=right && y>=height-FOOT-26 && y<height-FOOT)
            detail=x<(right+width)/2 ? "Clear paints the selection white." : "Reset restores the selected area's original markings.";
        if (x<LEFT && y>=153 && y<169) detail="Brush size    /    [ smaller    /    ] larger";
        if (x<LEFT && y>=189 && y<219) detail="Open color picker    /    Ctrl+C copies hex    /    Ctrl+V pastes";
        if (!detail.isEmpty()) hint=detail;
        g.drawString(font,font.plainSubstrByWidth(message.isEmpty() || !detail.isEmpty()?hint:message,width-10),6,height-12,message.isEmpty()?MUTED:GOLD,false);
        if (picker!=null) picker.render(g,width,height,x,y,partial);
    }

    private void openPicker() {
        drag = -1;
        picker=new StudioColorPicker(font,width,height,color,SWATCHES,savedColors,chosen -> {
            color=chosen;
            picker=null;
        });
    }

    private void resizeBrush(int delta) { radius=Mth.clamp(radius+delta,0,15); }

    private boolean filtering() { return tool==Tool.Smooth || tool==Tool.Blend; }

    private void chooseTool(Tool next) {
        if (next==Tool.Eyedropper && tool!=Tool.Eyedropper)
            previous=tool==Tool.Bucket || tool==Tool.Texture ? tool : Tool.Paint;
        tool=next;
    }

    private void view(boolean flat) {
        canvas.flat=flat;
        canvas.resetView();
        project=true;
    }

    private void begin() {
        if (undo.size() >= 24) undo.removeFirst();
        undo.addLast(canvas.paint.clone());
        redo.clear();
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
    }

    private void revertAll() {
        canvas.flat = false;
        select(0);
        if (Arrays.stream(canvas.paint).allMatch(pixel -> pixel == 0)) {
            message = "Already showing the original skin.";
            return;
        }
        begin();
        Arrays.fill(canvas.paint, 0);
        changed();
        message = dirty ? "Original skin restored. Save to keep it or Undo to go back." : "Original skin restored. Undo to go back.";
    }

    private void replace(int value) {
        begin();
        BitSet mask = canvas.masks.get(canvas.selected);
        for (int i=mask.nextSetBit(0);i>=0;i=mask.nextSetBit(i+1)) canvas.paint[i]=value;
        changed();
    }

    private void fill(int start) {
        int target = canvas.color(start);
        BitSet seen = new BitSet();
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        queue.add(start);
        while (!queue.isEmpty()) {
            int i = queue.removeFirst();
            if (!canvas.allowed(i) || seen.get(i) || canvas.color(i)!=target) continue;
            seen.set(i);
            canvas.paint[i]=color;
            if (i%canvas.side>0) queue.add(i-1);
            if (i%canvas.side<canvas.side-1) queue.add(i+1);
            queue.add(i-canvas.side);
            queue.add(i+canvas.side);
        }
    }

    private int hit(double x, double y) {
        if (x<LEFT || x>=right || y<TOP || y>=height-FOOT || canvas.texel==null) return -1;
        return (int)((y-TOP)*scale)*canvas.width + (int)((x-LEFT)*scale);
    }

    private void stamp(int uv) {
        int side = canvas.side;
        for (int dy=-radius;dy<=radius;dy++) for (int dx=-radius;dx<=radius;dx++) {
            if (dx*dx+dy*dy > radius*radius+radius || uv%side+dx<0 || uv%side+dx>=side) continue;
            int i = uv+dy*side+dx;
            if (!canvas.allowed(i)) continue;
            if (filtering()) {
                canvas.soften(i,undo.getLast(),strength,tool==Tool.Smooth);
                continue;
            }
            int value = color;
            if (tool==Tool.Texture) {
                int hash = (i*0x45d9f3b) ^ (i/side*0x9e3779b9);
                value = shade(color,.86f + ((hash>>>16)&7)*.04f);
            }
            canvas.paint[i]=tool==Tool.Erase ? 0 : value;
        }
        refresh=true;
    }

    // At low zoom a single screen pixel can cover several skin pixels. Join nearby
    // samples on a face but never draw a line across unrelated islands in the atlas.
    private void stroke(int from, int to) {
        int uv = canvas.texel[to];
        if (uv < 0) return;
        if (from >= 0 && canvas.texel[from] >= 0 && canvas.part[from] == canvas.part[to]) {
            int start = canvas.texel[from], side = canvas.side;
            int dx = uv%side - start%side, dy = uv/side - start/side;
            int steps = Math.max(Math.abs(dx), Math.abs(dy));
            if (steps <= 8) {
                for (int i=1;i<steps;i++)
                    stamp(start+Math.round(dx*i/(float)steps)+side*Math.round(dy*i/(float)steps));
            }
        }
        stamp(uv);
    }

    private void strength(double x) {
        strength=Mth.clamp((int)Math.round((x-5)*100/69),1,100);
    }

    @Override public boolean mouseClicked(double x,double y,int button) {
        if (wait>0) return true;
        if (picker!=null) {
            if (button==0) picker.click(x,y);
            return true;
        }
        if (button==1 && x>=right) { select(0); return true; }
        if (button==0) {
            for (Control c : controls) if (c.contains(x,y)) { c.action.run(); return true; }
            if (filtering() && x>=5 && x<75 && y>=171 && y<185) {
                drag=3;
                strength(x);
                return true;
            }
        }
        int index=hit(x,y);
        if (index<0) return false;
        if (button==1 || button==2) { drag=button; return true; }
        int uv=canvas.texel[index];
        if (uv<0) return true;
        if (tool==Tool.Eyedropper || hasAltDown()) {
            color=canvas.color(uv) | 0xff000000;
            if (tool==Tool.Eyedropper) tool=previous;
            message="";
        } else if (tool==Tool.Select) {
            if (canvas.flat) {
                for (int i=1;i<canvas.names.size();i++) if (canvas.masks.get(i).get(uv)) { select(i); break; }
            } else select(canvas.part[index]);
        } else if (tool==Tool.Bucket && hasShiftDown()) replace(color);
        else {
            begin();
            if (tool==Tool.Bucket) fill(uv);
            else { drag=0; stamp(uv); }
            changed();
        }
        return true;
    }

    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy) {
        if (picker!=null) { picker.move(x,y); return true; }
        if (drag==3) strength(x);
        else if (drag==2 || drag==1 && canvas.flat) {
            canvas.panX+=dx*scale;
            canvas.panY+=dy*scale;
            project=true;
        } else if (drag==1) {
            canvas.yaw+=dx*.015f;
            canvas.pitch+=dy*.015f;
            project=true;
        } else if (drag==0) {
            int steps = Math.max(1,(int)Math.ceil(Math.hypot(dx,dy)*scale));
            int previous=hit(x-dx,y-dy);
            for (int i=1;i<=steps;i++) {
                int h=hit(x-dx*(1-i/(double)steps),y-dy*(1-i/(double)steps));
                if (h>=0) stroke(previous,h);
                previous=h;
            }
            changed();
        }
        return drag>=0;
    }

    @Override public boolean mouseReleased(double x,double y,int button) {
        if (picker!=null) picker.release();
        drag=-1;
        return true;
    }

    @Override public boolean mouseScrolled(double x,double y,double sx,double sy) {
        if (picker!=null) return true;
        if (x>=right) scroll=Mth.clamp(scroll-(int)Math.signum(sy)*3,0,Math.max(0,canvas.names.size()-rows));
        else if (hit(x,y)>=0) {
            float next=Mth.clamp(canvas.zoom*(float)Math.pow(1.2,sy),.2f,64);
            canvas.panX+=((float)(x-LEFT)*scale-canvas.width*.5f-canvas.panX)*(1-next/canvas.zoom);
            canvas.panY+=((float)(y-TOP)*scale-canvas.height*.5f-canvas.panY)*(1-next/canvas.zoom);
            canvas.zoom=next;
            project=true;
        }
        return true;
    }

    @Override public boolean charTyped(char c,int mods) {
        if (picker==null) return super.charTyped(c,mods);
        picker.typed(c,mods);
        return true;
    }

    @Override public boolean keyPressed(int key,int scan,int mods) {
        if (wait>0 || drag==0) return true;
        if (picker!=null) { picker.key(key,scan,mods); return true; }
        if (key==GLFW.GLFW_KEY_LEFT_BRACKET) resizeBrush(-1);
        else if (key==GLFW.GLFW_KEY_RIGHT_BRACKET) resizeBrush(1);
        else if (!hasControlDown() && key==GLFW.GLFW_KEY_I) chooseTool(Tool.Eyedropper);
        else if (!hasControlDown() && key==GLFW.GLFW_KEY_G) chooseTool(Tool.Bucket);
        else if (hasControlDown() && key==GLFW.GLFW_KEY_Z) history(undo,redo);
        else if (hasControlDown() && key==GLFW.GLFW_KEY_Y) history(redo,undo);
        else if (hasControlDown() && key==GLFW.GLFW_KEY_S) save();
        else if (hasControlDown() && key==GLFW.GLFW_KEY_C)
            minecraft.keyboardHandler.setClipboard(String.format("#%06X",StudioColorPicker.toRgb(color)));
        else if (hasControlDown() && key==GLFW.GLFW_KEY_V) {
            String hex=minecraft.keyboardHandler.getClipboard().trim().replaceFirst("^#","");
            if (hex.matches("[0-9a-fA-F]{6}")) color=StudioColorPicker.toPaint(Integer.parseInt(hex,16));
        }
        else return super.keyPressed(key,scan,mods);
        return true;
    }
}
