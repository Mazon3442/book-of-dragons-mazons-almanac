package local.bodaddon.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.magister.liberanimalium.anim.clip.BoneMemory;
import net.magister.liberanimalium.anim.clip.ClipPlayer;
import net.magister.liberanimalium.anim.core.clip.Clip;
import net.magister.liberanimalium.anim.core.clip.Easing;
import net.magister.liberanimalium.anim.core.rig.Skeleton;
import net.magister.liberanimalium.body.anim.binding.PlayBehavior;
import net.magister.liberanimalium.render.CompiledBodies;

/**
 * A pose to look at the paint in: the model's rest pose, or a moment of one of the dragon's own animations. {@code stance} is what
 * the animation plays on top of, or null: walking only moves the legs, and leaves the wings folded as they are when standing.
 */
record DragonPose(String name, Clip clip, Clip stance) {
    static final DragonPose REST = new DragonPose("rest", null, null);
    private static final List<String> SHOWN = List.of("idle", "walk", "fly", "glide", "sit", "sleep");

    /** The poses this dragon has animations for, the rest pose first. */
    static List<DragonPose> of(CompiledBodies.Body body) {
        List<DragonPose> poses = new ArrayList<>(List.of(REST));
        var clips = body.compiled().clips().clips();
        for (String name : SHOWN) {
            Clip found = find(clips, name);
            if (found != null) poses.add(new DragonPose(name, found, name.equals("walk") ? find(clips, "idle") : null));
        }
        return poses;
    }

    private static Clip find(Map<String, Clip> clips, String name) {
        Clip numbered = null;
        for (var entry : clips.entrySet()) {
            // FAUNA may put a prefix in front of a clip's name.
            String key = entry.getKey().toLowerCase(Locale.ROOT);
            String last = key.substring(key.lastIndexOf('.') + 1);
            if (last.equals(name)) return entry.getValue();
            if (last.equals(name + "1")) numbered = entry.getValue();
        }
        return numbered;
    }

    String key() { return "pose." + name; }

    /** A skeleton of our own in this pose. The live dragon is not touched. */
    Skeleton skeleton(CompiledBodies.Body body) {
        var skeleton = new Skeleton(body.rig());
        skeleton.pose().rest();
        if (clip == null) return skeleton;
        var memory = new BoneMemory(skeleton);
        var player = new ClipPlayer();
        if (stance != null) player.add("bodaddon_stance", 0, Easing.LINEAR).play(stance, PlayBehavior.HOLD_ON_LAST_FRAME);
        player.add("bodaddon_pose", 0, Easing.LINEAR).play(clip, PlayBehavior.HOLD_ON_LAST_FRAME);
        // The first update starts the clip. A quarter of the way in, wings and legs are well into the movement.
        double length = length(clip);
        for (int i = 0; i <= 4; i++) player.update(memory, length * i / 16, key -> {});
        return skeleton;
    }

    /** Flying clips do not say how long they are and report Double.MAX_VALUE, so go by their longest track. */
    private static double length(Clip clip) {
        double limit = 72000;
        if (clip.length() < limit) return clip.length();
        double longest = 0;
        for (var track : clip.tracks()) if (track.length() < limit) longest = Math.max(longest, track.length());
        return longest > 0 ? longest : 20;
    }
}
