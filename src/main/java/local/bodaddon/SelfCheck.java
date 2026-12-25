package local.bodaddon;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import local.bodaddon.Safeguard.Feature;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;

/**
 * Checks at startup that everything the Almanac calls in Book of Dragons, the FAUNA Engine and Beyond the Bond is still there.
 *
 * <p>Book of Dragons updates often, and any version from 1.4.2 up may load alongside the Almanac. Without this check a removed
 * or renamed method is only found the first time a feature runs it, which is in the middle of play with a dragon involved. Here
 * the Almanac reads its own compiled classes, lists every method and field they use in those mods, and looks each one up in the
 * installed mods' classes. Any feature that would hit something missing is switched off before the world loads, with one log
 * line naming exactly what is missing. Nothing here loads or runs another mod's code: it only reads class files.
 */
public final class SelfCheck {
    private static final String OURS = "local/bodaddon/";
    private static final String[] CHECKED = {"net/magister/", "dev/beyondthebond/"};

    /** Where each feature starts. Every class of ours these reach (outside {@link #SHARED}) counts as part of the feature. */
    static final Map<Feature, List<String>> ROOTS = new LinkedHashMap<>();
    static {
        ROOTS.put(Feature.STABLE_PLATE, List.of("stable/StableEvents", "stable/PlateData", "stable/StableSignBlock", "stable/StablePlateItem"));
        ROOTS.put(Feature.SAGEFRUIT, List.of("dragon/DragonFriendships", "item/SagefruitItem"));
        ROOTS.put(Feature.EELS, List.of("eel/EelDread"));
        ROOTS.put(Feature.CHEST_FEEDING, List.of("dragon/DragonSaddlebagFeeding"));
        ROOTS.put(Feature.DRAGON_NIP, List.of("item/DragonNipItem"));
        ROOTS.put(Feature.DRAGON_CARE, List.of("item/DragonCareItem", "item/DragonTreatItem", "item/DragonPoulticeItem"));
        ROOTS.put(Feature.TROUGH, List.of("trough/FeedingTroughBlockEntity"));
        ROOTS.put(Feature.REPELLENT, List.of("repel/DragonRepel"));
        ROOTS.put(Feature.RATINGS, List.of("BodAddonConfig"));
        ROOTS.put(Feature.EDITOR, List.of("editor/DragonEdits", "editor/SketchbookSessions", "editor/DragonEditEvents",
            "editor/DragonEditorItem", "editor/SketchbookItem", "client/LiveSlots", "client/SketchbookScreen"));
        ROOTS.put(Feature.PAINTING, List.of("editor/DragonPaint", "client/PaintedSkins", "client/DragonStudio"));
        ROOTS.put(Feature.MAKING_PEACE, List.of("dragon/MakingPeace"));
        ROOTS.put(Feature.GRUDGE_WARNINGS, List.of("dragon/GrudgeWarnings"));
        ROOTS.put(Feature.MIND_REPAIR, List.of("dragon/MindRepair"));
        ROOTS.put(Feature.BEYOND_THE_BOND, List.of("compat/BeyondTheBond"));
    }

    /**
     * Classes every feature touches only for registries, settings or logging, and feature classes another feature only reads
     * from behind its own Safeguard (the Stable Sign lists troughs, grudges and Beyond the Bond comfort; the Dragon Editor
     * has the button that opens painting). Following them would
     * tie features together, so one broken piece would switch off others that merely mention it. Each is still checked as the
     * root of its own feature.
     */
    static final Set<String> SHARED = Set.of("BodAddon", "BodAddonConfig", "ModItems", "ModBlocks", "ModEffects", "ModEntities",
        "Safeguard", "SelfCheck", "trough/FeedingTroughBlockEntity", "dragon/GrudgeWarnings", "compat/BeyondTheBond",
        "editor/DragonPaint", "client/PaintedSkins", "client/DragonStudio");

    /** Members our code reaches by name through reflection, which the class scan cannot see: {class of ours, their class, member}. */
    static final String[][] BY_NAME = {
        {"BodAddonConfig", "net/magister/liberanimalium/genetics/config/SpeciesGeneticsConfig", "attributeRanges"},
        {"stable/StableEvents", "net/magister/liberanimalium/fauna/know/Obedience", "forced"},
        {"dragon/MindRepair", "net/magister/liberanimalium/fauna/arbiter/Arbiter", "smoothed"},
        {"dragon/MindRepair", "net/magister/liberanimalium/fauna/know/Obedience", "value"},
        {"editor/DragonEdits", "net/magister/liberanimalium/fauna/know/SocialBook", "put"},
        {"editor/DragonEdits", "net/magister/liberanimalium/fauna/identity/Temper", "values"},
        {"editor/DragonEdits", "net/magister/liberanimalium/chassis/component/IncapacitationComponent", "stageTimerTicks"},
        {"editor/DragonEdits", "net/magister/liberanimalium/chassis/component/IncapacitationComponent", "tickInjuryStageTimer"},
        {"editor/DragonEdits", "net/magister/bookofdragons/entity/base/dragon/DragonBase", "woundGroundedTicks"},
        {"editor/DragonEdits", "net/magister/bookofdragons/entity/base/dragon/DragonBase", "woundDamage"},
        {"editor/DragonEdits", "net/magister/bookofdragons/entity/base/dragon/DragonBase", "DATA_WOUND_GROUNDED"},
        {"client/LiveSlots", "net/magister/liberanimalium/genetics/client/GeneticsTextureCompositor", "loadNativeImage"},
        {"client/LiveSlots", "net/magister/liberanimalium/genetics/client/GeneticsTextureCompositor", "detectActiveChannels"},
    };

    /** Something we use that the installed mods do not have, and which of our classes uses it. */
    public record Missing(String user, String what) {
        @Override public String toString() { return what.replace('/', '.') + " (used by " + user.replace('/', '.') + ")"; }
    }

    /** Runs the check and switches off every feature that would reach something missing. Returns what was missing. */
    public static List<Missing> run() {
        Report report;
        try {
            report = check(FMLEnvironment.dist == Dist.DEDICATED_SERVER, local.bodaddon.compat.BeyondTheBond.loaded());
        } catch (IOException | RuntimeException e) {
            // The check itself must never stop the game: the Safeguard still catches problems as they happen.
            BodAddon.LOGGER.warn("Mazon's Almanac could not run its startup check; features will be checked as they run instead", e);
            return List.of();
        }
        if (report.missing.isEmpty()) {
            BodAddon.LOGGER.info("Mazon's Almanac startup check: all {} uses of Book of Dragons and FAUNA Engine found", report.checked);
            return report.missing;
        }
        BodAddon.LOGGER.warn("Mazon's Almanac startup check: {} of {} uses are missing from the installed mods: {}",
            report.missing.size(), report.checked, report.missing);
        report.broken.forEach((feature, missing) -> Safeguard.disable(feature,
            "it uses " + String.join(", ", missing.stream().map(Missing::toString).toList()) + ", which the installed mods do not have"));
        return report.missing;
    }

    /** The result of a check: what is missing, which features it breaks, and how many uses were looked up. */
    public record Report(List<Missing> missing, Map<Feature, List<Missing>> broken, int checked, Set<String> unowned) {}

    /**
     * @param server         skip our client-only classes, which a dedicated server never loads
     * @param beyondTheBond  whether Beyond the Bond is installed; without it, uses of it are not checked
     */
    public static Report check(boolean server, boolean beyondTheBond) throws IOException {
        return check(server, beyondTheBond, Set.of());
    }

    /** As {@link #check(boolean, boolean)}, treating the members in {@code pretendMissing} ("owner.name") as gone: for tests. */
    static Report check(boolean server, boolean beyondTheBond, Set<String> pretendMissing) throws IOException {
        Lookup lookup = new Lookup();
        Map<String, List<Missing>> missingByClass = new HashMap<>();
        Map<String, Set<String>> uses = new HashMap<>();
        List<Missing> missing = new ArrayList<>();
        int checked = 0;
        Set<String> touching = new HashSet<>();

        ArrayDeque<String> queue = new ArrayDeque<>();
        Set<String> seen = new HashSet<>();
        ROOTS.values().forEach(roots -> roots.forEach(r -> queue.add(OURS + r)));
        queue.add(OURS + "BodAddon");
        while (!queue.isEmpty()) {
            String name = queue.poll();
            if (!seen.add(name) || (server && name.startsWith(OURS + "client/"))) continue;
            ClassFile file = lookup.get(name);
            if (file == null) continue;
            Set<String> ourUses = new LinkedHashSet<>();
            for (String other : file.classes) {
                if (other.startsWith(OURS)) {
                    String outer = other.contains("$") ? other.substring(0, other.indexOf('$')) : other;
                    ourUses.add(other);
                    ourUses.add(outer);
                    queue.add(other);
                    queue.add(outer);
                }
            }
            uses.put(name, ourUses);
            for (String[] ref : file.refs) {
                String owner = ref[0];
                if (!checked(owner, beyondTheBond)) continue;
                touching.add(name);
                checked++;
                String problem = pretendMissing.contains(owner + "." + ref[1]) ? ref[3] + " " + owner + "." + ref[1]
                    : lookup.find(owner, ref[1], ref[2], ref[3].equals("field"));
                if (problem != null) record(missing, missingByClass, name, problem);
            }
        }
        for (String[] byName : BY_NAME) {
            String user = OURS + byName[0];
            if (!seen.contains(user) || (server && user.startsWith(OURS + "client/"))) continue;
            checked++;
            String problem = lookup.findByName(byName[1], byName[2]);
            if (problem != null) record(missing, missingByClass, user, problem);
        }

        Map<Feature, List<Missing>> broken = new LinkedHashMap<>();
        Set<String> owned = new HashSet<>();
        for (var entry : ROOTS.entrySet()) {
            Set<String> reach = reach(entry.getValue(), uses);
            owned.addAll(reach);
            for (String cls : reach) {
                List<Missing> found = missingByClass.get(cls);
                if (found != null) broken.computeIfAbsent(entry.getKey(), f -> new ArrayList<>()).addAll(found);
            }
        }
        Set<String> unowned = new HashSet<>(touching);
        unowned.removeAll(owned);
        unowned.removeIf(cls -> cls.startsWith(OURS + "spatial/"));   // the Spatial GUI hooks guard themselves
        return new Report(missing, broken, checked, unowned);
    }

    private static void record(List<Missing> missing, Map<String, List<Missing>> byClass, String user, String what) {
        Missing m = new Missing(user, what);
        missing.add(m);
        byClass.computeIfAbsent(user, u -> new ArrayList<>()).add(m);
    }

    private static boolean checked(String owner, boolean beyondTheBond) {
        if (owner.startsWith("dev/beyondthebond/")) return beyondTheBond;
        for (String prefix : CHECKED) if (owner.startsWith(prefix)) return true;
        return false;
    }

    private static Set<String> reach(List<String> roots, Map<String, Set<String>> uses) {
        Set<String> reached = new HashSet<>();
        ArrayDeque<String> queue = new ArrayDeque<>();
        roots.forEach(r -> queue.add(OURS + r));
        while (!queue.isEmpty()) {
            String name = queue.poll();
            if (!reached.add(name)) continue;
            for (String next : uses.getOrDefault(name, Set.of())) {
                if (!SHARED.contains(next.substring(OURS.length()))) queue.add(next);
            }
        }
        return reached;
    }

    /** Reads class files from the game's class loader, without loading the classes. */
    static final class Lookup {
        private final Map<String, ClassFile> cache = new HashMap<>();
        private final ClassLoader loader = SelfCheck.class.getClassLoader();

        ClassFile get(String name) throws IOException {
            if (cache.containsKey(name)) return cache.get(name);
            ClassFile file = null;
            try (InputStream in = loader.getResourceAsStream(name + ".class")) {
                if (in != null) file = ClassFile.read(in.readAllBytes());
            }
            cache.put(name, file);
            return file;
        }

        /** Null if found; otherwise a description of what is missing. */
        String find(String owner, String name, String descriptor, boolean field) throws IOException {
            if (get(owner) == null) return "class " + owner;
            return has(owner, name, descriptor, field, new HashSet<>()) ? null
                : (field ? "field " : "method ") + owner + "." + name + " " + descriptor;
        }

        String findByName(String owner, String name) throws IOException {
            ClassFile file = get(owner);
            if (file == null) return "class " + owner;
            return file.fields.containsKey(name) || file.methodNames.contains(name) ? null : "member " + owner + "." + name;
        }

        /**
         * Whether {@code owner} or a type it inherits from declares the member. Inherited Minecraft and JDK types are read too,
         * since a method Book of Dragons removed must not count as found just because its class extends Minecraft's. Only a
         * Minecraft or JDK class whose file cannot be read is taken on trust.
         */
        private boolean has(String owner, String name, String descriptor, boolean field, Set<String> visited) throws IOException {
            if (!visited.add(owner)) return false;
            ClassFile file = get(owner);
            if (file == null) return !checked(owner, true);
            if (field ? descriptor.equals(file.fields.get(name)) : file.methods.contains(name + descriptor)) return true;
            if (name.equals("<init>")) return false;   // constructors are not inherited
            if (file.superName != null && has(file.superName, name, descriptor, field, visited)) return true;
            for (String i : file.interfaces) if (has(i, name, descriptor, field, visited)) return true;
            return false;
        }
    }

    /** Just enough of a class file: what it references, what it declares, and what it extends. */
    static final class ClassFile {
        final List<String[]> refs = new ArrayList<>();       // {owner, name, descriptor, "field" or "method"}
        final Set<String> classes = new LinkedHashSet<>();   // every class named in the constant pool
        final Map<String, String> fields = new HashMap<>();  // name -> descriptor
        final Set<String> methods = new HashSet<>();         // name + descriptor
        final Set<String> methodNames = new HashSet<>();
        String superName;
        final List<String> interfaces = new ArrayList<>();

        static ClassFile read(byte[] bytes) throws IOException {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
            if (in.readInt() != 0xCAFEBABE) throw new IOException("not a class file");
            in.readUnsignedShort();
            in.readUnsignedShort();
            int count = in.readUnsignedShort();
            Object[] pool = new Object[count];
            int[] tags = new int[count];
            for (int i = 1; i < count; i++) {
                int tag = in.readUnsignedByte();
                tags[i] = tag;
                switch (tag) {
                    case 1 -> pool[i] = in.readUTF();
                    case 3, 4 -> in.readInt();
                    case 5, 6 -> { in.readLong(); i++; }
                    case 7, 8, 16, 19, 20 -> pool[i] = in.readUnsignedShort();
                    case 9, 10, 11, 12, 17, 18 -> pool[i] = new int[] {in.readUnsignedShort(), in.readUnsignedShort()};
                    case 15 -> { in.readUnsignedByte(); in.readUnsignedShort(); }
                    default -> throw new IOException("unknown constant pool tag " + tag);
                }
            }
            ClassFile file = new ClassFile();
            for (int i = 1; i < count; i++) {
                if (tags[i] == 7) {
                    String name = (String) pool[(Integer) pool[i]];
                    if (!name.startsWith("[")) file.classes.add(name);
                } else if (tags[i] == 9 || tags[i] == 10 || tags[i] == 11) {
                    int[] ref = (int[]) pool[i];
                    int[] nameAndType = (int[]) pool[ref[1]];
                    String owner = (String) pool[(Integer) pool[ref[0]]];
                    if (owner.startsWith("[")) continue;   // array methods such as clone()
                    file.refs.add(new String[] {owner, (String) pool[nameAndType[0]], (String) pool[nameAndType[1]],
                        tags[i] == 9 ? "field" : "method"});
                }
            }
            in.readUnsignedShort();
            in.readUnsignedShort();
            int superIndex = in.readUnsignedShort();
            file.superName = superIndex == 0 ? null : (String) pool[(Integer) pool[superIndex]];
            int interfaces = in.readUnsignedShort();
            for (int i = 0; i < interfaces; i++) file.interfaces.add((String) pool[(Integer) pool[in.readUnsignedShort()]]);
            for (int kind = 0; kind < 2; kind++) {
                int members = in.readUnsignedShort();
                for (int m = 0; m < members; m++) {
                    in.readUnsignedShort();
                    String name = (String) pool[in.readUnsignedShort()];
                    String descriptor = (String) pool[in.readUnsignedShort()];
                    if (kind == 0) file.fields.put(name, descriptor);
                    else {
                        file.methods.add(name + descriptor);
                        file.methodNames.add(name);
                    }
                    int attributes = in.readUnsignedShort();
                    for (int a = 0; a < attributes; a++) {
                        in.readUnsignedShort();
                        in.skipNBytes(in.readInt() & 0xFFFFFFFFL);
                    }
                }
            }
            return file;
        }
    }

    private SelfCheck() {}
}
