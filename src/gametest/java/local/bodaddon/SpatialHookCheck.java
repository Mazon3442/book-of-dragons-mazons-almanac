package local.bodaddon;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Proves the Spatial GUI hooks attached. They are written to fail quietly (an update that renames a method makes a hook do
 * nothing instead of crashing), so a broken hook leaves no error to catch. Instead this reads the Spatial GUI classes as
 * Mixin exported them after changing them, and checks that each hook is actually called from inside them: a call to the
 * hook appears in the class only if Mixin found where to put it.
 */
public final class SpatialHookCheck {
    /** Each Spatial GUI class we hook, and the hook methods that must be called from it. */
    static final Map<String, List<String>> HOOKS = Map.of(
        "org/tastytrash/spatialGUI/util/RenderUtil",
            List.of("dragonSpatial$useRenderedCamera", "dragonSpatial$shiftQuadOrigin", "dragonSpatial$shiftCylinderOrigin"),
        "org/tastytrash/spatialGUI/render/WorldScreenRenderer",
            List.of("dragonSpatial$captureCamera", "dragonSpatial$resetCamera"));

    /** Loads each hooked class so Mixin changes and exports it. */
    public static void loadTargets() throws ClassNotFoundException {
        for (String target : HOOKS.keySet()) Class.forName(target.replace('/', '.'), false, SpatialHookCheck.class.getClassLoader());
    }

    /** The hooks that are not called from their class in {@code exportDir} (Mixin's {@code .mixin.out/class}). Empty is good. */
    public static List<String> missing(Path exportDir) throws IOException {
        List<String> missing = new ArrayList<>();
        for (var entry : HOOKS.entrySet()) {
            Path file = exportDir.resolve(entry.getKey() + ".class");
            if (!Files.exists(file)) {
                missing.add(entry.getKey() + " was never changed by a mixin (no export at " + file + ")");
                continue;
            }
            SelfCheck.ClassFile cls = SelfCheck.ClassFile.read(Files.readAllBytes(file));
            for (String hook : entry.getValue()) {
                boolean called = cls.refs.stream().anyMatch(ref -> ref[0].equals(entry.getKey()) && ref[1].contains(hook));
                if (!called) missing.add(hook + " is not called from " + entry.getKey());
            }
        }
        return missing;
    }

    private SpatialHookCheck() {}
}
