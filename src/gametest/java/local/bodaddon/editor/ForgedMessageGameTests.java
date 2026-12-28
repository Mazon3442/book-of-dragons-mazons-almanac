package local.bodaddon.editor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.UUID;

import com.mojang.authlib.GameProfile;
import local.bodaddon.Safeguard;
import local.bodaddon.dragon.Dragons;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A modified client can send the server anything. These send the Editor and Sketchbook messages a cheat client could: broken
 * numbers, indexes out of range, targets that are not dragons or are out of reach. None of it may change a dragon, throw, or
 * trip the Safeguard (which would switch the Editor off for every player).
 */
@GameTestHolder("bodaddon")
@PrefixGameTestTemplate(false)
public final class ForgedMessageGameTests {
    private static final float[] BROKEN = {Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY};
    private static final int[] BAD_INDEXES = {-1, 9_999, Integer.MIN_VALUE, Integer.MAX_VALUE};

    @GameTest(template = "empty")
    public static void editorIgnoresBrokenNumbersAndBadTargets(GameTestHelper helper) {
        FaunaCreature dragon = SketchbookGameTests.dragon(helper);
        ServerPlayer creative = creative(helper, dragon);
        SketchbookGameTests.capturePackets(creative, new ArrayList<>());
        dragon.setHealth(dragon.getMaxHealth() / 2);
        String before = describe(creative, dragon);
        try {
            for (float value : BROKEN) {
                for (EditAction action : new EditAction[] {EditAction.SET_HEALTH, EditAction.SET_BOND, EditAction.SET_TRAIT, EditAction.SET_VARIANT}) {
                    DragonEdits.handle(creative, new EditorPayloads.Act(dragon.getId(), action, 0, value));
                }
            }
            for (int index : BAD_INDEXES) {
                DragonEdits.handle(creative, new EditorPayloads.Act(dragon.getId(), EditAction.SET_TRAIT, index, 0.5F));
                DragonEdits.handle(creative, new EditorPayloads.Act(dragon.getId(), EditAction.SET_VARIANT, index, 0));
                DragonEdits.handle(creative, new EditorPayloads.Act(dragon.getId(), EditAction.SET_VARIANT, 0, index));
                DragonEdits.handle(creative, new EditorPayloads.Act(dragon.getId(), EditAction.SET_MAX_HEALTH, index, 0));
            }
            helper.assertTrue(describe(creative, dragon).equals(before),
                "Broken numbers and indexes must leave the dragon as it was:\n  before " + before + "\n  after  " + describe(creative, dragon));
            helper.assertTrue(Float.isFinite(dragon.getHealth()), "Health must never become NaN or infinite");

            // Targets that are not a dragon in reach.
            DragonEdits.handle(creative, new EditorPayloads.Act(creative.getId(), EditAction.SET_HEALTH, 0, 1));
            DragonEdits.handle(creative, new EditorPayloads.Act(Integer.MAX_VALUE, EditAction.SET_HEALTH, 0, 1));
            DragonEdits.handle(creative, new EditorPayloads.Act(-1, EditAction.TAME, 0, 0));
            creative.setPos(dragon.position().add(40, 0, 0));
            DragonEdits.handle(creative, new EditorPayloads.Act(dragon.getId(), EditAction.SET_HEALTH, 0, 1));
            DragonEdits.handle(creative, new EditorPayloads.Act(dragon.getId(), EditAction.TAME, 0, 0));
            helper.assertTrue(describe(creative, dragon).equals(before), "A dragon out of reach must not be edited");
            helper.assertTrue(!dragon.isTame(), "A dragon out of reach must not be tamed");
            helper.assertTrue(Safeguard.isOn(Safeguard.Feature.EDITOR), "Forged messages must be refused, not trip the Safeguard");
        } finally {
            Safeguard.resetForTests();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void sketchbookIgnoresForgedSlotsAndTokens(GameTestHelper helper) {
        FaunaCreature dragon = SketchbookGameTests.dragon(helper);
        ServerPlayer owner = SketchbookGameTests.player(helper, dragon);
        Dragons.adopt(dragon, owner.getUUID());
        Dragons.setBond(dragon, owner.getUUID(), 1000);
        SketchbookGameTests.holdBook(owner);
        SketchbookGameTests.capturePackets(owner, new ArrayList<>());
        var open = SketchbookSessions.open(owner, dragon, InteractionHand.OFF_HAND);
        helper.assertTrue(open != null, "The owner can open the Sketchbook");
        String looks = Arrays.toString(Arrays.stream(VariantEdits.rows(dragon)).mapToInt(VariantRow::current).toArray());
        try {
            for (int slot : BAD_INDEXES) {
                helper.assertTrue(SketchbookSessions.paste(owner, open.token(), slot) == null, "Pasting from slot " + slot + " must be refused");
            }
            UUID forged = UUID.randomUUID();
            helper.assertTrue(SketchbookSessions.paste(owner, forged, 0) == null, "A forged token cannot paste");
            helper.assertTrue(SketchbookSessions.revert(owner, forged) == null, "A forged token cannot revert");
            SketchbookSessions.saveLook(owner, forged);
            SketchbookSessions.close(owner, forged);
            VariantRow row = open.rows()[0];
            var badSlot = new EditorPayloads.SketchbookChoice(open.token(), row.locus(), Integer.MAX_VALUE,
                net.minecraft.resources.ResourceLocation.parse(row.ids()[0]));
            var badLocus = new EditorPayloads.SketchbookChoice(open.token(), "not_a_locus", row.slot(),
                net.minecraft.resources.ResourceLocation.parse(row.ids()[0]));
            helper.assertTrue(SketchbookSessions.change(owner, badSlot) == null, "A slot the dragon does not have is refused");
            helper.assertTrue(SketchbookSessions.change(owner, badLocus) == null, "A body part the dragon does not have is refused");
            String after = Arrays.toString(Arrays.stream(VariantEdits.rows(dragon)).mapToInt(VariantRow::current).toArray());
            helper.assertTrue(after.equals(looks), "Forged Sketchbook messages must not change the dragon's looks: " + looks + " -> " + after);
            helper.assertTrue(SketchbookSessions.revert(owner, open.token()) != null, "A forged close must not end the real session");
            helper.assertTrue(Safeguard.isOn(Safeguard.Feature.EDITOR), "Forged messages must be refused, not trip the Safeguard");
        } finally {
            Safeguard.resetForTests();
        }
        helper.succeed();
    }

    private static ServerPlayer creative(GameTestHelper helper, FaunaCreature dragon) {
        var level = helper.getLevel();
        ServerPlayer player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "ForgedEditor"),
            ClientInformation.createDefault()) {
            @Override public boolean isCreative() { return true; }
        };
        player.setPos(dragon.position());
        return player;
    }

    private static String describe(ServerPlayer player, FaunaCreature dragon) {
        EditorState state = DragonEdits.snapshot(player, dragon);
        int[] looks = Arrays.stream(state.variants()).mapToInt(VariantRow::current).toArray();
        return "health=" + state.health() + "/" + state.maxHealth() + " bond=" + state.bond() + " step=" + state.healthStep()
            + " traits=" + Arrays.toString(state.traits()) + " looks=" + Arrays.toString(looks);
    }
}
