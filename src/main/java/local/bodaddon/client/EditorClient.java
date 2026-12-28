package local.bodaddon.client;

import local.bodaddon.dragon.Dragons;
import local.bodaddon.editor.EditorState;
import local.bodaddon.editor.EditorPayloads.SketchbookPage;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.minecraft.client.Minecraft;

/** Client entry point for the editor; the only place the screen is referenced from shared code. */
public final class EditorClient {
    public static void show(EditorState state) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof DragonEditorScreen open && open.entityId() == state.entityId()) {
            open.refresh(state);
        } else {
            mc.setScreen(new DragonEditorScreen(state));
        }
    }

    public static void showSketchbook(SketchbookPage page) {
        Minecraft mc = Minecraft.getInstance();
        if (page.opening()) {
            mc.setScreen(new SketchbookScreen(page));
        } else if (mc.screen instanceof SketchbookScreen open) {
            open.refresh(page);
        }
    }

    /** Works out the stats of every dragon in sight again, after the server sent its ratings. */
    public static void refreshDragons() {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        for (var entity : level.entitiesForRendering()) {
            if (Dragons.of(entity) instanceof FaunaCreature dragon && dragon.isAlive()) Dragons.refreshStats(dragon);
        }
    }

    private EditorClient() {}
}
