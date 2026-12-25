package local.bodaddon;

import java.io.IOException;
import java.util.Set;

import local.bodaddon.compat.BeyondTheBond;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The startup check. Run against the mods installed for the tests, it is also the fastest way to learn what a new Book of
 * Dragons or FAUNA release broke: build against it and this test lists every missing method by name.
 */
@GameTestHolder("bodaddon")
@PrefixGameTestTemplate(false)
public final class SelfCheckGameTests {
    @GameTest(template = "empty")
    public static void everythingTheAlmanacUsesIsInstalled(GameTestHelper helper) throws IOException {
        // Client classes too: the check only reads class files, so it can cover them on a server.
        SelfCheck.Report report = SelfCheck.check(false, BeyondTheBond.loaded());
        helper.assertTrue(report.missing().isEmpty(), "Missing from the installed mods: " + report.missing());
        helper.assertTrue(report.checked() > 300, "The check should look up hundreds of uses, but found only " + report.checked()
            + ": it is probably not reading the other mods' classes");
        helper.assertTrue(report.unowned().isEmpty(),
            "These classes use Book of Dragons or FAUNA but belong to no feature in SelfCheck.ROOTS: " + report.unowned());
        helper.succeed();
    }

    /** Painting hooks FAUNA's renderer and reads its models. Losing either switches off painting, and leaves the Dragon Editor on. */
    @GameTest(template = "empty")
    public static void aChangedRendererSwitchesOffOnlyPainting(GameTestHelper helper) throws IOException {
        for (String gone : new String[] {"net/magister/liberanimalium/render/FaunaRenderer.getTextureLocationCached",
                "net/magister/liberanimalium/render/CompiledBodies.of"}) {
            SelfCheck.Report report = SelfCheck.check(false, BeyondTheBond.loaded(), Set.of(gone));
            helper.assertTrue(report.broken().keySet().equals(Set.of(Safeguard.Feature.PAINTING)),
                "Without " + gone + " only painting is affected: " + report.broken().keySet());
        }
        helper.succeed();
    }

    /** One missing method switches off exactly the features that reach it, before they run, and nothing else. */
    @GameTest(template = "empty")
    public static void aMissingMethodSwitchesOffOnlyTheFeaturesThatUseIt(GameTestHelper helper) throws IOException {
        SelfCheck.Report report = SelfCheck.check(false, BeyondTheBond.loaded(),
            Set.of("net/magister/bookofdragons/entity/base/dragon/DragonBase.isFavoriteFood"));
        helper.assertTrue(report.missing().size() == 1, "Exactly the pretend-missing method is reported: " + report.missing());
        helper.assertTrue(report.broken().keySet().equals(Set.of(Safeguard.Feature.CHEST_FEEDING, Safeguard.Feature.TROUGH)),
            "Only chest feeding and the Trough pick favorite foods, so only they are affected: " + report.broken().keySet());
        try {
            report.broken().keySet().forEach(f -> Safeguard.disable(f, "a test pretended a method was missing"));
            helper.assertFalse(Safeguard.isOn(Safeguard.Feature.TROUGH), "The Trough is off");
            helper.assertTrue(Safeguard.isOn(Safeguard.Feature.STABLE_PLATE) && Safeguard.isOn(Safeguard.Feature.EDITOR),
                "Features that never use the missing method keep running");
        } finally {
            Safeguard.resetForTests();
        }

        SelfCheck.Lookup lookup = new SelfCheck.Lookup();
        String dragon = "net/magister/bookofdragons/entity/base/dragon/DragonBase";
        helper.assertTrue(lookup.find(dragon, "isTame", "()Z", false) == null, "A real method is found");
        helper.assertTrue(lookup.find(dragon, "getHealth", "()F", false) == null, "A method inherited from Minecraft is found");
        helper.assertTrue(lookup.find(dragon, "isTame", "(I)Z", false) != null, "A changed signature counts as missing");
        helper.assertTrue(lookup.find(dragon, "flyToTheMoon", "()V", false) != null, "A method that does not exist is missing");
        helper.assertTrue(lookup.find(dragon + "Gone", "isTame", "()Z", false) != null, "A class that does not exist is missing");
        helper.succeed();
    }
}
