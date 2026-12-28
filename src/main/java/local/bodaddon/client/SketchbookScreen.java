package local.bodaddon.client;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;

import com.mojang.blaze3d.systems.RenderSystem;
import local.bodaddon.BodAddon;
import local.bodaddon.editor.EditorPayloads.SketchbookChoice;
import local.bodaddon.editor.EditorPayloads.SketchbookClose;
import local.bodaddon.editor.EditorPayloads.SketchbookPaste;
import local.bodaddon.editor.EditorPayloads.SketchbookRevert;
import local.bodaddon.editor.EditorPayloads.SketchbookSaveLook;
import local.bodaddon.editor.EditorPayloads.SketchbookPage;
import local.bodaddon.editor.SketchbookPageItem;
import local.bodaddon.editor.VariantRow;
import net.magister.bookofdragons.client.gui.book.PageTurn;
import local.bodaddon.dragon.Dragons;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;
import org.lwjgl.system.MemoryStack;

import static local.bodaddon.client.VariantsPanel.ROWS_PER_PAGE;
import static local.bodaddon.client.VariantsPanel.swatch;

final class SketchbookScreen extends Screen {
    private static final int BOOK_W = 256;
    private static final int BOOK_H = 171;
    private static final int SHEET_X = 129;
    private static final int SHEET_Y = 8;
    private static final int SHEET_W = 116;
    private static final int SHEET_H = 145;
    private static final int ROW_X = 9;
    private static final int ROW_Y = 27;
    private static final int ROW_W = 98;
    private static final int ROW_STEP = 21;
    private static final VariantsPanel.Skin PAPER = VariantsPanel.Skin.PAPER;
    private static final ResourceLocation BOOK = art("book_open");
    private static final ResourceLocation SHEET = art("page_blank");
    private static final ResourceLocation BOOKMARK = art("bookmark");
    private static final int SAVED_LOOKS = -1;
    private static final int MAX_TURNING_PAGES = 4;

    private final VariantsPanel variants = new VariantsPanel();
    private final List<FlyingPage> flying = new ArrayList<>(MAX_TURNING_PAGES);
    private final Deque<Integer> queuedTurns = new ArrayDeque<>();
    private SketchbookPage state;
    private VariantsPanel.OptionList options;
    private List<SavedLook> saved = List.of();
    private boolean saves;
    private float ribbonOffset;
    private long ribbonFrame;
    private boolean draggingDragon;
    private float bookScale = 1;
    private int left, top;
    private int page;
    private int returnFocus = -1;

    SketchbookScreen(SketchbookPage state) {
        super(Component.translatable("bodaddon.sketchbook.title"));
        this.state = state;
    }

    private static ResourceLocation art(String file) {
        return ResourceLocation.fromNamespaceAndPath(BodAddon.MOD_ID, "textures/gui/sketchbook/" + file + ".png");
    }

    private FaunaCreature dragon() {
        return minecraft != null && minecraft.level != null && Dragons.of(minecraft.level.getEntity(state.entityId())) instanceof FaunaCreature dragon
            ? dragon : null;
    }

    @Override
    protected void init() {
        // Reserve room on both sides for the extended ribbon while keeping the book centered.
        float fit = Math.min(width / (BOOK_W + 32F), height * 0.86F / BOOK_H);
        bookScale = Math.min(2F, fit);
        left = Math.round((width / bookScale - BOOK_W) / 2);
        top = Math.round((height / bookScale - BOOK_H) / 2);
        variants.rebuild(dragon(), state.rows());
        page = Math.min(page, variants.pages() - 1);
        options = null;
        int x = left + SHEET_X + ROW_X;
        int y = top + SHEET_Y + ROW_Y;
        if (variants.pickerRow >= 0) {
            VariantRow row = variants.shown[variants.pickerRow];
            options = addRenderableWidget(variants.new OptionList(font, PAPER, x, y, ROW_W, row, index -> choose(row, index)));
            addRenderableWidget(new InkButton(x + 67, y - 17, 31, 13, PAPER.text(Component.translatable("gui.back")), this::closePicker));
        } else if (saves) {
            saved = carriedPages();
            for (int i = 0; i < Math.min(saved.size(), ROWS_PER_PAGE); i++) {
                SavedLook look = saved.get(i);
                addWidget(new InkButton(x, y + i * ROW_STEP, ROW_W, ROW_STEP,
                    Component.translatable("bodaddon.sketchbook.saves.row", look.name()),
                    () -> {
                        if (flying.isEmpty()) PacketDistributor.sendToServer(new SketchbookPaste(state.token(), look.slot()));
                    }));
            }
            addLookButtons();
            addRenderableWidget(new Bookmark(left + BOOK_W - 15, top + 20));
        } else {
            for (int i = 0; i < ROWS_PER_PAGE; i++) {
                int index = page * ROWS_PER_PAGE + i;
                if (index >= variants.shown.length) break;
                VariantRow row = variants.shown[index];
                var button = addWidget(new InkButton(x, y + i * ROW_STEP, ROW_W, ROW_STEP,
                    Component.translatable("bodaddon.sketchbook.row", row.label(), row.options()[row.current()]),
                    () -> openPicker(index)));
                if (index == returnFocus) setFocused(button);
            }
            if (variants.pages() > 1) {
                addPageCorner(left + 16, -1, "‹", "bodaddon.sketchbook.previous");
                addPageCorner(left + 226, 1, "›", "bodaddon.sketchbook.next");
            }
            addLookButtons();
            addRenderableWidget(new Bookmark(left + BOOK_W - 15, top + 20));
        }
    }

    private void addLookButtons() {
        int gap = 8;
        int undo = font.width(PAPER.text(Component.translatable("bodaddon.sketchbook.revert"))) + 4;
        int save = font.width(PAPER.text(Component.translatable("bodaddon.sketchbook.save"))) + 4;
        int x = left + 70 - (undo + gap + save) / 2;
        int y = top + 140;
        x = addLookButton(x, y, "bodaddon.sketchbook.revert", "bodaddon.sketchbook.revert.narration",
            () -> PacketDistributor.sendToServer(new SketchbookRevert(state.token())), true);
        addLookButton(x - 4 + gap, y, "bodaddon.sketchbook.save", "bodaddon.sketchbook.save.narration",
            () -> PacketDistributor.sendToServer(new SketchbookSaveLook(state.token())), true);
    }

    private void toggleSaves() {
        if (!flying.isEmpty() || !queuedTurns.isEmpty()) return;
        if (ConfigClient.pageFlip() != ConfigClient.PageFlip.OFF) {
            flying.add(new FlyingPage(saves ? SAVED_LOOKS : page, saves ? page : SAVED_LOOKS,
                saves ? -1 : 1, Util.getMillis(), PageTurn.SHEET_MS));
        }
        saves = !saves;
        rebuildWidgets();
    }

    /** Sketchbook Pages of this dragon's species in the inventory. */
    private List<SavedLook> carriedPages() {
        List<SavedLook> found = new ArrayList<>();
        FaunaCreature target = dragon();
        if (target == null || minecraft == null || minecraft.player == null) return found;
        var inventory = minecraft.player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            var stack = inventory.getItem(i);
            if (SketchbookPageItem.species(stack).equals(Dragons.speciesId(target))) {
                found.add(new SavedLook(i, SketchbookPageItem.dragonName(stack)));
            }
        }
        return found;
    }

    private int addLookButton(int x, int y, String label, String narration, Runnable action, boolean enabled) {
        Component text = PAPER.text(Component.translatable(label));
        int width = font.width(text) + 4;
        InkButton button = addRenderableWidget(new InkButton(x, y, width, 10, Component.translatable(narration), action));
        button.visibleText = text;
        button.active = enabled;
        return x + width + 4;
    }

    private void addPageCorner(int x, int delta, String glyph, String narration) {
        InkButton button = addRenderableWidget(new InkButton(x, top + (delta < 0 ? 132 : 138), 18, 16,
            Component.translatable(narration), () -> requestTurn(delta)));
        button.pageCorner = true;
        button.visibleText = Component.literal(glyph);
        button.active = Mth.clamp(page + delta, 0, variants.pages() - 1) != page;
    }

    void refresh(SketchbookPage fresh) {
        if (!state.token().equals(fresh.token())) return;
        state = fresh;
        flying.forEach(leaf -> leaf.turn.invalidate());
        rebuildWidgets();
        if (options != null) setFocused(options);
    }

    @Override
    public void tick() {
        FaunaCreature target = dragon();
        if (target == null || !target.isAlive() || minecraft.player == null
            || !minecraft.player.canInteractWithEntity(target, 0.0)
            || !target.isTame() || !minecraft.player.getUUID().equals(Dragons.ownerId(target))) {
            onClose();
        } else if (variants.lookChanged(target)) {
            rebuildWidgets();
            if (options != null) setFocused(options);
        }
    }

    private void choose(VariantRow row, int index) {
        ResourceLocation palette = ResourceLocation.tryParse(row.ids()[index]);
        if (palette != null && minecraft.getConnection() != null) {
            PacketDistributor.sendToServer(new SketchbookChoice(state.token(), row.locus(), row.slot(), palette));
        }
    }

    private void openPicker(int index) {
        if (!flying.isEmpty()) return;
        returnFocus = index;
        variants.openPicker(index);
        rebuildWidgets();
        setFocused(options);
    }

    private void closePicker() {
        variants.closePicker();
        variants.resetView();
        rebuildWidgets();
        if (returnFocus >= 0 && returnFocus / ROWS_PER_PAGE == page) {
            int button = returnFocus % ROWS_PER_PAGE;
            if (button < children().size()) setFocused(children().get(button));
        }
        returnFocus = -1;
    }

    private void requestTurn(int delta) {
        if (options != null || saves) return;
        int destination = page;
        for (int pending : queuedTurns) destination += pending;
        if (destination + delta < 0 || destination + delta >= variants.pages()) return;
        if (flying.isEmpty() && queuedTurns.isEmpty()) {
            startTurn(delta, Util.getMillis(), PageTurn.SHEET_MS);
        } else if (flying.size() + queuedTurns.size() < MAX_TURNING_PAGES) {
            queuedTurns.addLast(delta);
            long now = Util.getMillis();
            if (!flying.isEmpty() && flying.getFirst().direction == delta) flying.forEach(leaf -> leaf.speedUp(now));
        }
    }

    private void startTurn(int delta, long now, long duration) {
        int destination = Mth.clamp(page + delta, 0, variants.pages() - 1);
        if (destination == page) return;
        if (ConfigClient.pageFlip() != ConfigClient.PageFlip.OFF) {
            flying.add(new FlyingPage(page, destination, delta, now, duration));
        }
        page = destination;
        rebuildWidgets();
    }

    private void advanceTurns(long now) {
        while (!flying.isEmpty() && flying.getFirst().fraction(now) >= 1) {
            flying.removeFirst().turn.close();
        }
        if (queuedTurns.isEmpty()) return;
        if (!flying.isEmpty()) {
            FlyingPage last = flying.getLast();
            if (last.direction != queuedTurns.getFirst() || now - last.launched < PageTurn.MIN_GAP_MS) return;
        }
        long duration = flying.isEmpty() ? PageTurn.SHEET_MS : flying.getLast().duration;
        startTurn(queuedTurns.removeFirst(), now, duration);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        super.renderBackground(g, mx, my, partial);
        g.pose().pushPose();
        try {
            g.pose().scale(bookScale, bookScale, 1);
            super.render(g, Mth.floor(mx / bookScale), Mth.floor(my / bookScale), partial);
        } finally {
            g.pose().popPose();
        }
        if (saves && flying.isEmpty()) savesTooltip(mx / bookScale, my / bookScale);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        long now = Util.getMillis();
        advanceTurns(now);
        blitBook(g, left, top, 0, 0, BOOK_W, BOOK_H);
        int x = left + SHEET_X;
        int y = top + SHEET_Y;
        int restingPage = saves ? SAVED_LOOKS : page;
        if (!flying.isEmpty() && flying.getFirst().direction < 0) restingPage = flying.getFirst().from;
        drawSheet(g, x, y, restingPage, mx, my, flying.isEmpty());
        drawPortrait(g, left, top, 0);
        for (FlyingPage leaf : flying) leaf.turn.shadow(g, x, y, leaf.angle(now));
        var raised = flying.stream().sorted(Comparator.comparingDouble(leaf -> Mth.sin(leaf.angle(now) * Mth.PI))).toList();
        for (FlyingPage leaf : raised) {
            int movingPage = leaf.direction > 0 ? leaf.from : leaf.to;
            leaf.turn.draw(g, x, y, leaf.angle(now),
                (graphics, px, py, targetHeight) -> drawSheet(graphics, px, py, movingPage, -1, -1, false),
                this::drawFlyingPortrait);
        }
    }

    private void blitBook(GuiGraphics g, int x, int y, int u, int v, int w, int h) {
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        RenderSystem.enableBlend();
        try {
            g.blit(BOOK, x, y, u, v, w, h, BOOK_W, BOOK_H);
        } finally {
            if (!blend) RenderSystem.disableBlend();
        }
    }

    private void drawFlyingPortrait(GuiGraphics g, int x, int y, int targetHeight) {
        int portraitX = SHEET_X - SHEET_W;
        blitBook(g, x, y, portraitX, SHEET_Y, SHEET_W, SHEET_H);
        drawPortrait(g, x - portraitX, y - SHEET_Y, targetHeight);
    }

    private void drawPortrait(GuiGraphics g, int bookX, int bookY, int targetHeight) {
        Component title = PAPER.title(getTitle());
        g.drawString(font, title, bookX + 70 - font.width(title) / 2, bookY + 16, PAPER.ink, false);
        PAPER.drawCentered(g, font, Component.literal(state.name()), bookX + 70, bookY + 37, 101, PAPER.secondary);
        Component bond = state.nextNeed() > 0
            ? Component.translatable("bodaddon.sketchbook.bond_next", state.bond(), state.nextNeed(),
                Component.translatable("bodaddon.sketchbook.tier." + state.nextTier()))
            : Component.translatable("bodaddon.sketchbook.bond", state.bond());
        PAPER.drawCentered(g, font, bond, bookX + 70, bookY + 26, 101, PAPER.secondary);
        FaunaCreature target = dragon();
        if (target != null) drawPortraitDragon(g, target, bookX, bookY, targetHeight);
    }

    private void drawPortraitDragon(GuiGraphics g, FaunaCreature target, int bookX, int bookY, int targetHeight) {
        int x1 = bookX + 19;
        int y1 = bookY + 51;
        int x2 = bookX + 121;
        int y2 = bookY + 129;
        var matrix = g.pose().last().pose();
        double scale = minecraft.getWindow().getGuiScale();
        int framebufferHeight = targetHeight == 0 ? minecraft.getWindow().getHeight() : targetHeight;
        Vector3f lo = matrix.transformPosition(x1, y1, 0, new Vector3f());
        Vector3f hi = matrix.transformPosition(x2, y2, 0, new Vector3f());
        int clipX = Mth.floor(lo.x * scale);
        int clipY = framebufferHeight - Mth.ceil(hi.y * scale);
        int clipWidth = Mth.ceil(hi.x * scale) - clipX;
        int clipHeight = framebufferHeight - Mth.floor(lo.y * scale) - clipY;
        g.flush();
        var dispatcher = minecraft.getEntityRenderDispatcher();
        var picked = dispatcher.crosshairPickEntity;
        boolean nameVisible = target.isCustomNameVisible();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var previous = stack.mallocInt(4);
            boolean scissored = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
            GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, previous);
            RenderSystem.enableScissor(clipX, clipY, clipWidth, clipHeight);
            try {
                dispatcher.crosshairPickEntity = null;
                target.setCustomNameVisible(false);
                variants.renderDragon(g, target, x1, y1, x2, y2);
            } finally {
                dispatcher.crosshairPickEntity = picked;
                target.setCustomNameVisible(nameVisible);
                if (scissored) RenderSystem.enableScissor(previous.get(0), previous.get(1), previous.get(2), previous.get(3));
                else RenderSystem.disableScissor();
            }
        }
    }

    private void drawBlankSheet(GuiGraphics g, int x, int y) {
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        RenderSystem.enableBlend();
        try {
            g.blit(SHEET, x, y, 0, 0, SHEET_W, SHEET_H, SHEET_W, SHEET_H);
        } finally {
            if (!blend) RenderSystem.disableBlend();
        }
    }

    private void drawSheet(GuiGraphics g, int x, int y, int sheetPage, int mx, int my, boolean live) {
        drawBlankSheet(g, x, y);
        boolean picking = live && options != null;
        Component heading = picking ? Component.literal(variants.shown[variants.pickerRow].label())
            : Component.translatable(sheetPage == SAVED_LOOKS ? "bodaddon.sketchbook.saves" : "bodaddon.sketchbook.heading");
        if (picking) {
            PAPER.drawFitted(g, font, heading, x + ROW_X, y + 11, 64, PAPER.ink);
        } else {
            Component title = PAPER.title(heading);
            int titleX = x + (SHEET_W - font.width(title)) / 2;
            g.drawString(font, title, titleX, y + 8, PAPER.ink, false);
            g.fill(titleX - 3, y + 20, titleX + font.width(title) + 3, y + 21, 0x8067351B);
            g.fill(titleX + 2, y + 22, titleX + font.width(title) / 2, y + 23, 0x5067351B);
        }
        if (picking) return;
        if (sheetPage == SAVED_LOOKS) {
            drawSaves(g, x, y, mx, my, live);
            return;
        }
        if (variants.shown.length == 0) {
            g.drawWordWrap(font, PAPER.text(Component.translatable("bodaddon.sketchbook.no_variants")), x + ROW_X, y + ROW_Y, ROW_W, PAPER.secondary);
        }
        for (int i = 0; i < ROWS_PER_PAGE; i++) {
            int index = sheetPage * ROWS_PER_PAGE + i;
            if (index >= variants.shown.length) break;
            int rx = x + ROW_X;
            int ry = y + ROW_Y + i * ROW_STEP;
            boolean hot = live && ((mx >= rx && mx < rx + ROW_W && my >= ry && my < ry + ROW_STEP)
                || (i < children().size() && children().get(i).isFocused()));
            drawRow(g, variants.shown[index], rx, ry, hot);
        }
        if (variants.pages() > 1) {
            Component number = PAPER.text(Component.translatable("bodaddon.sketchbook.page", sheetPage + 1, variants.pages()));
            g.drawString(font, number, x + (SHEET_W - font.width(number)) / 2, y + 134, PAPER.secondary, false);
        }
    }

    private void drawSaves(GuiGraphics g, int x, int y, int mx, int my, boolean live) {
        if (saved.isEmpty()) {
            g.drawWordWrap(font, PAPER.text(Component.translatable("bodaddon.sketchbook.saves.none")), x + ROW_X, y + ROW_Y, ROW_W, PAPER.secondary);
            return;
        }
        for (int i = 0; i < Math.min(saved.size(), ROWS_PER_PAGE); i++) {
            int rx = x + ROW_X;
            int ry = y + ROW_Y + i * ROW_STEP;
            boolean hot = live && ((mx >= rx && mx < rx + ROW_W && my >= ry && my < ry + ROW_STEP)
                || (i < children().size() && children().get(i).isFocused()));
            if (hot) highlightRow(g, rx, ry);
            int accent = hot ? PAPER.accent : PAPER.secondary;
            String name = saved.get(i).name().isEmpty() ? "?" : saved.get(i).name();
            PAPER.drawFitted(g, font, Component.literal(name), rx, ry + 5, ROW_W - 10, PAPER.ink);
            g.drawString(font, "›", rx + ROW_W - 5, ry + 5, accent, false);
        }
    }

    /** What a saved look does when clicked or, with none saved, how to save one. */
    private void savesTooltip(double mx, double my) {
        int x = left + SHEET_X + ROW_X;
        int y = top + SHEET_Y + ROW_Y;
        int rows = Math.max(1, Math.min(saved.size(), ROWS_PER_PAGE));
        if (mx < x || mx >= x + ROW_W || my < y || my >= y + rows * ROW_STEP) return;
        setTooltipForNextRenderPass(Component.translatable(saved.isEmpty() ? "bodaddon.sketchbook.saves.none.tip" : "bodaddon.sketchbook.paste"));
    }

    private static void highlightRow(GuiGraphics g, int x, int y) {
        g.fill(x - 2, y - 1, x + ROW_W + 2, y + 18, 0x35A26426);
        g.fill(x, y + 18, x + ROW_W, y + 19, 0x807A4320);
    }

    private void drawRow(GuiGraphics g, VariantRow row, int x, int y, boolean hot) {
        if (hot) highlightRow(g, x, y);
        int accent = hot ? PAPER.accent : PAPER.secondary;
        PAPER.drawFitted(g, font, Component.literal(row.label()), x, y, ROW_W, PAPER.ink);
        int textX = x;
        if (row.color()) {
            SketchbookDecor.drawDab(g, swatch(row.ids()[row.current()]), x, y + 8, row.locus().hashCode() + row.slot());
            textX += SketchbookDecor.DAB_W + 3;
        }
        PAPER.drawFitted(g, font, Component.literal(row.options()[row.current()]), textX, y + 9,
            x + ROW_W - textX - 10, accent);
        g.drawString(font, "›", x + ROW_W - 5, y + 9, accent, false);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        mx /= bookScale;
        my /= bookScale;
        if (button == 0 && overDragon(mx, my)) {
            draggingDragon = true;
            return true;
        }
        boolean wasPicking = options != null;
        boolean clicked = super.mouseClicked(mx, my, button);
        if (!wasPicking && options != null) setFocused(options);
        return clicked;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (draggingDragon && button == 0) {
            variants.turn(dx / bookScale);
            return true;
        }
        return super.mouseDragged(mx / bookScale, my / bookScale, button, dx / bookScale, dy / bookScale);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        draggingDragon = false;
        return super.mouseReleased(mx / bookScale, my / bookScale, button);
    }

    private boolean overDragon(double mx, double my) {
        return mx >= left + 17 && mx < left + 123 && my >= top + 49 && my < top + 131;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        mx /= bookScale;
        my /= bookScale;
        if (sy == 0) return super.mouseScrolled(mx, my, sx, sy);
        if (overDragon(mx, my)) {
            variants.zoom(sy);
            return true;
        }
        if (options == null && !saves && mx >= left + SHEET_X && mx < left + SHEET_X + SHEET_W && my >= top && my < top + BOOK_H) {
            requestTurn(sy > 0 ? -1 : 1);
            return true;
        }
        return super.mouseScrolled(mx, my, sx, sy);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (options != null && key == GLFW.GLFW_KEY_ESCAPE) {
            closePicker();
            return true;
        }
        if (saves && key == GLFW.GLFW_KEY_ESCAPE) {
            toggleSaves();
            return true;
        }
        if (options == null && (key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_RIGHT)) {
            requestTurn(key == GLFW.GLFW_KEY_LEFT ? -1 : 1);
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void resize(net.minecraft.client.Minecraft mc, int width, int height) {
        flying.forEach(leaf -> leaf.turn.close());
        super.resize(mc, width, height);
    }

    @Override
    public void removed() {
        flying.forEach(leaf -> leaf.turn.close());
        flying.clear();
        if (minecraft.getConnection() != null && minecraft.getConnection().getConnection().isConnected()) {
            PacketDistributor.sendToServer(new SketchbookClose(state.token()));
        }
        super.removed();
    }

    private static final class FlyingPage {
        final SketchbookPageTurn turn = new SketchbookPageTurn(SHEET_W, SHEET_H);
        final int from, to, direction;
        final long launched;
        private long start, duration;

        FlyingPage(int from, int to, int direction, long now, long duration) {
            this.from = from;
            this.to = to;
            this.direction = direction;
            this.launched = now;
            this.start = now;
            this.duration = duration;
        }

        float fraction(long now) { return Mth.clamp((now - start) / (float) duration, 0, 1); }

        float angle(long now) {
            float t = fraction(now);
            float eased = t * t * (3 - 2 * t);
            return direction > 0 ? eased : 1 - eased;
        }

        void speedUp(long now) {
            float t = fraction(now);
            duration = Math.round(Math.max(PageTurn.SHEET_MS / PageTurn.MAX_SPEED, duration / PageTurn.SPEED_UP));
            start = now - Math.round(t * duration);
        }
    }

    private record SavedLook(int slot, String name) {}

    private final class Bookmark extends AbstractButton {
        Bookmark(int x, int y) {
            super(x, y, 26, 11, Component.translatable("bodaddon.sketchbook.bookmark"));
        }

        @Override public void onPress() { toggleSaves(); }
        @Override protected void updateWidgetNarration(NarrationElementOutput out) { defaultButtonNarrationText(out); }

        @Override
        protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
            long now = Util.getMillis();
            float target = saves ? 5 : isHoveredOrFocused() ? 3 : 0;
            float step = ConfigClient.pageFlip() == ConfigClient.PageFlip.OFF ? 5 : Math.min(5, (now - ribbonFrame) / 32F);
            ribbonFrame = now;
            ribbonOffset += Mth.clamp(target - ribbonOffset, -step, step);
            int extension = Math.round(ribbonOffset);
            setWidth(26 + extension);
            int x = getX() - 4;
            int y = getY() - 1;
            boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
            RenderSystem.enableBlend();
            try {
                g.blit(BOOKMARK, x, y, 0, 0, 14 + extension, 13, 32, 13);
                g.blit(BOOKMARK, x + 14 + extension, y, 14, 0, 18, 13, 32, 13);
            } finally {
                if (!blend) RenderSystem.disableBlend();
            }
            if (isFocused()) g.fill(getX(), y + 12, getX() + width, y + 13, PAPER.accent);
        }
    }

    private final class InkButton extends AbstractButton {
        private final Runnable action;
        private Component visibleText;
        private boolean pageCorner;

        InkButton(int x, int y, int w, int h, Component label, Runnable action) {
            super(x, y, w, h, label);
            this.action = action;
            this.visibleText = label;
        }

        @Override public void onPress() { action.run(); }
        @Override protected void updateWidgetNarration(NarrationElementOutput out) { defaultButtonNarrationText(out); }

        @Override
        protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
            if (!active || (pageCorner && !flying.isEmpty())) return;
            int x = getX() + (width - font.width(visibleText)) / 2;
            int y = getY() + (height - 8) / 2;
            g.drawString(font, visibleText, x, y, isHoveredOrFocused() ? PAPER.accent : PAPER.ink, false);
            if (isFocused()) g.fill(x, y + 9, x + font.width(visibleText), y + 10, PAPER.accent);
        }
    }
}
