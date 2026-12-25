package local.bodaddon.client;

import java.util.List;
import java.util.Locale;

/** The parts a player thinks in. Every bone of a dragon's model belongs to one, going by the bone's name. */
enum DragonRegion {
    WHOLE, HEAD, BODY, LEFT_WING, RIGHT_WING, WINGS, LEGS, TAIL;

    private static final List<String> TAILS = List.of("tail");
    private static final List<String> WING = List.of("wing", "membrane");
    private static final List<String> HEADS = List.of("head", "jaw", "eye", "horn", "ear", "tongue", "teeth", "tooth", "snout",
        "nose", "nostril", "brow", "mouth", "lip", "cheek", "chin", "skull", "fang", "pupil", "beak", "whisker");
    private static final List<String> LEG = List.of("leg", "foot", "feet", "toe", "thigh", "shin", "calf", "knee", "ankle", "hoof",
        "paw", "claw", "arm", "upperarm", "lowerarm", "forearm", "hand", "talon");
    private static final List<String> TRUNK = List.of("body", "neck", "chest", "torso", "hip", "pelvis", "belly", "throat");

    String key() { return "part." + name().toLowerCase(Locale.ROOT); }

    /** Splits camelCase, digits and separators into lower case words. */
    private static List<String> words(String bone) {
        return List.of(bone.replaceAll("([a-z])([A-Z])", "$1 $2").toLowerCase(Locale.ROOT).replaceAll("[^a-z]+", " ").trim().split(" "));
    }

    private static boolean any(List<String> words, List<String> parts) {
        for (String word : words) for (String part : parts)
            // Short names hide in longer words, such as "ear" in "forearm", so they must start the word.
            if (part.length() > 3 ? word.contains(part) : word.startsWith(part) && word.length() <= part.length() + 1) return true;
        return false;
    }

    /** The region a bone's own name points to, or null if the name says nothing. */
    static DragonRegion of(String bone) {
        List<String> words = words(bone);
        if (any(words, TAILS)) return TAIL;
        if (any(words, WING)) {
            for (String word : words) {
                if (word.equals("l") || word.startsWith("left")) return LEFT_WING;
                if (word.equals("r") || word.startsWith("right")) return RIGHT_WING;
            }
            return WINGS;
        }
        if (any(words, HEADS)) return HEAD;
        if (any(words, LEG)) return LEGS;
        return any(words, TRUNK) ? BODY : null;
    }
}
