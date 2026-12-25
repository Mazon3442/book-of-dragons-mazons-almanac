package local.bodaddon.client;

import static local.bodaddon.client.StudioArt.*;

import java.awt.Color;
import java.util.List;
import java.util.function.IntConsumer;
import local.bodaddon.client.StudioArt.Plate;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

/** The picker works in display RGB. Convert to NativeImage's ABGR only at the boundary. */
final class StudioColorPicker {
    private final Font font;
    private final int left, top, before;
    private final EditBox hex;
    private final IntConsumer finish;
    private final List<Integer> palette;
    private final SavedColors saved;
    private String status = "";
    private int rgb, drag = -1;
    private float hue, saturation, value;

    StudioColorPicker(Font font, int width, int height, int color, List<Integer> palette, SavedColors saved, IntConsumer finish) {
        this.font = font;
        this.palette = palette;
        this.saved = saved;
        this.finish = finish;
        left = (width-268)/2;
        top = (height-226)/2;
        before = toRgb(color);
        hex = new EditBox(font,left+186,top+52,72,16,Component.translatable("bodaddon.studio.picker.hex_color"));
        hex.setMaxLength(7);
        hex.setFilter(s -> s.matches("#?[0-9a-fA-F]{0,6}"));
        hex.setResponder(s -> {
            if (valid()) setRgb(Integer.parseInt(s.replace("#",""),16));
        });
        choose(before);
    }

    private void centered(GuiGraphics g, String s, int x, int y, int color) {
        g.drawString(font,s,x-font.width(s)/2,y,color,false);
    }

    static int toRgb(int abgr) { return Integer.reverseBytes(abgr) >>> 8; }
    static int toPaint(int rgb) { return 0xff000000 | Integer.reverseBytes(rgb) >>> 8; }
    private boolean valid() { return hex.getValue().matches("#?[0-9a-fA-F]{6}"); }

    private void setRgb(int next) {
        if (next == rgb) return;
        rgb = next;
        float[] hsv = Color.RGBtoHSB(rgb>>16,rgb>>8&255,rgb&255,null);
        if (hsv[1] > 0) hue = hsv[0];
        saturation = hsv[1];
        value = hsv[2];
    }

    private void choose(int next) {
        setRgb(next);
        hex.setValue(String.format("#%06X",rgb));
    }

    void render(GuiGraphics g, int width, int height, int mx, int my, float partial) {
        g.fill(0,0,width,height,0xb0101218);
        int x=left, y=top;
        panel(g,x,y,268,226);
        g.drawString(font,text("picker.heading"),x+10,y+9,BONE,false);
        g.drawString(font,text("picker.before"),x+164,y+9,BONE,false);
        g.drawString(font,text("picker.after"),x+216,y+9,BONE,false);
        g.fill(x+164,y+23,x+210,y+45,0xff000000|before);
        g.fill(x+212,y+23,x+258,y+45,0xff000000|rgb);
        for (int i=0;i<128;i++) {
            g.fillGradient(x+10+i,y+23,x+11+i,y+135,Color.HSBtoRGB(hue,i/127f,1),0xff000000);
        }
        for (int i=0;i<112;i++)
            g.fill(x+144,y+23+i,x+156,y+24+i,Color.HSBtoRGB(i/111f,1,1));
        int cx=x+10+Math.round(127*saturation), cy=y+23+Math.round(111*(1-value));
        g.renderOutline(cx-3,cy-3,7,7,0xff000000);
        g.renderOutline(cx-2,cy-2,5,5,0xffffffff);
        g.renderOutline(x+143,y+22+Math.round(111*hue),14,3,0xffffffff);
        g.drawString(font,text("picker.hex"),x+164,y+56,BONE,false);
        hex.setTextColor(valid()?BONE:0xffff8674);
        hex.render(g,mx,my,partial);
        for (int c=0;c<3;c++) {
            int shift=(2-c)*8, sy=y+77+20*c, channel=rgb>>shift&255;
            g.drawString(font,"RGB".substring(c,c+1),x+165,sy+1,BONE,false);
            for (int i=0;i<58;i++)
                g.fill(x+175+i,sy,x+176+i,sy+10,0xff000000 | (rgb & ~(255<<shift)) | (i*255/57)<<shift);
            g.renderOutline(x+174+Math.round(channel*57f/255),sy-1,3,12,BONE);
            g.drawString(font,Integer.toString(channel),x+239,sy+1,BONE,false);
        }
        g.drawString(font,text("picker.hsv",Math.round(hue*360),Math.round(saturation*100),Math.round(value*100)),x+10,y+143,BONE,false);
        for (int i=0;i<12;i++) {
            int sx=x+10+i*12;
            g.fill(sx,y+162,sx+11,y+181,0xff000000|toRgb(palette.get(i)));
        }
        plate(g,x+162,y+162,46,19,Plate.NORMAL);
        plate(g,x+211,y+162,47,19,valid() ? Plate.CLOTH : Plate.NORMAL);
        centered(g,text("picker.cancel"),x+185,y+168,BONE);
        centered(g,text("picker.apply"),x+234,y+168,valid()?BONE:OFF);
        boolean hover = mx>=x+162 && mx<x+258 && my>=y+138 && my<y+157;
        plate(g,x+162,y+138,96,19,hover ? Plate.HOVER : Plate.NORMAL);
        centered(g,text(saved.contains(rgb) ? "picker.remove" : "picker.save"),x+210,y+144,valid()?BONE:OFF);
        g.drawString(font,text("picker.saved",saved.size(),SavedColors.LIMIT),x+10,y+188,BONE,false);
        String info = status;
        for (int i=0;i<SavedColors.LIMIT;i++) {
            int sx=x+10+i*15;
            g.fill(sx,y+201,sx+14,y+216,0xff14171e);
            if (i>=saved.size()) continue;
            int swatch=saved.get(i);
            boolean over=mx>=sx && mx<sx+14 && my>=y+201 && my<y+216;
            g.fill(sx,y+201,sx+14,y+216,0xff000000|swatch);
            if (over || swatch==rgb) g.renderOutline(sx,y+201,14,15,BONE);
            if (over) info=String.format("#%06X",swatch);
        }
        g.drawString(font,info,x+258-font.width(info),y+188,BONE,false);
    }

    void click(double mx,double my) {
        int x=(int)mx-left, y=(int)my-top;
        drag=-1;
        hex.setFocused(hex.mouseClicked(mx,my,0));
        status="";
        if (x>=162 && x<258 && y>=138 && y<157 && valid()) {
            status=saved.toggle(rgb);
        } else if (y>=201 && y<216 && x>=10 && x<10+saved.size()*15 && (x-10)%15<14) {
            choose(saved.get((x-10)/15));
        } else if (y>=162 && y<181) {
            if (x>=10 && x<154) choose(toRgb(palette.get((x-10)/12)));
            else if (x>=162 && x<208) finish.accept(toPaint(before));
            else if (x>=211 && x<258 && valid()) finish.accept(toPaint(rgb));
        } else if (y>=23 && y<135) {
            if (x>=10 && x<138) drag=0;
            else if (x>=144 && x<156) drag=1;
            else if (x>=164 && x<210 && y<45) choose(before);
            else if (x>=175 && x<233 && y>=77 && y<127 && (y-77)%20<10) drag=2+(y-77)/20;
            move(mx,my);
        }
    }

    void move(double mx,double my) {
        if (drag<0) return;
        float x=(float)mx-left, y=(float)my-top;
        if (drag>=2) {
            int shift=(4-drag)*8;
            choose((rgb & ~(255<<shift)) | Mth.clamp(Math.round((x-175)*255/57),0,255)<<shift);
            return;
        }
        if (drag==0) {
            saturation=Mth.clamp((x-10)/127,0,1);
            value=1-Mth.clamp((y-23)/111,0,1);
        } else hue=Mth.clamp((y-23)/111,0,1);
        rgb=Color.HSBtoRGB(hue,saturation,value)&0xffffff;
        choose(rgb);
    }

    void release() { drag=-1; }
    void typed(char c,int mods) { hex.charTyped(c,mods); }
    void key(int key,int scan,int mods) {
        if (key==GLFW.GLFW_KEY_ESCAPE) finish.accept(toPaint(before));
        else if (key==GLFW.GLFW_KEY_ENTER && valid()) finish.accept(toPaint(rgb));
        else hex.keyPressed(key,scan,mods);
    }
}
