package local.bodaddon.editor;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import local.bodaddon.BodAddon;
import local.bodaddon.BodAddonConfig;
import net.magister.liberanimalium.genetics.GeneticsSpawner;
import net.magister.liberanimalium.genetics.config.SpeciesGeneticsConfig;
import net.magister.liberanimalium.genetics.config.SpeciesGeneticsConfigRegistry;
import net.magister.bookofdragons.entity.base.dragon.DragonBase;
import net.magister.liberanimalium.chassis.component.GenotypeComponent;
import net.magister.liberanimalium.genetics.Locus;
import net.magister.liberanimalium.genetics.PaletteDraws;
import net.magister.liberanimalium.genetics.PalettePoolRegistry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/**
 * Colour and pattern edits. A dragon's look is its {@link PaletteDraws}: for every colour or structure locus, and for
 * every expression slot of it, the palette or pattern drawn from the species' pool. A layer with two pattern slots
 * (a wing with two overlapping patterns, say) therefore has two pattern draws and two colour draws, and each one is its
 * own row. A row's options are that locus' pool, so only looks the species can naturally have are offered. Rows are
 * rebuilt from the dragon on both sides of the packet, so a row index plus an option index is all the client sends.
 */
public final class VariantEdits {
    private static final String[] RARITY_ORDER = {"COMMON", "UNCOMMON", "RARE", "VERY_RARE"};
    private static final String BLANK = "blank";
    private static final String[] PARENTS = {"c1", "c2"};
    /** Upper bound when scanning a locus for the slots the dragon actually has draws for. */
    private static final int MAX_SLOTS = 8;

    private record Row(Locus locus, int slot, int slots, List<ResourceLocation> options, int current) {}

    /** The palette showing on one row: what a Sketchbook Page stores. */
    public record Look(String locus, int slot, ResourceLocation palette) {}

    private VariantEdits() {}

    /** Every row, all options free: the creative editor. */
    public static VariantRow[] rows(DragonBase d) { return rows(d, -1); }

    /**
     * Rows for the sketchbook. {@code bond} is the owner's bond with the dragon (0 to 1000); options of a rarity that needs more
     * are marked with the bond they need. A negative bond marks nothing.
     */
    public static VariantRow[] rows(DragonBase d, int bond) {
        return rowsOf(d).stream().map(r -> new VariantRow(
            r.locus().getDisplayName(),
            r.locus().name(),
            r.slot(),
            r.locus().getCategory() == Locus.LocusCategory.COLOR,
            r.options().stream().map(VariantEdits::prettify).toArray(String[]::new),
            r.options().stream().map(ResourceLocation::toString).toArray(String[]::new),
            r.current(),
            bondNeeded(d.speciesId(), r, bond))).toArray(VariantRow[]::new);
    }

    /** For each option of a row, the bond (0 to 100) still missing before it may be chosen, else 0. The shown option is always free. */
    private static int[] bondNeeded(String species, Row row, int bond) {
        int[] needed = new int[row.options().size()];
        if (bond < 0) return needed;
        Map<String, List<ResourceLocation>> pool = PalettePoolRegistry.getPoolMap(species, row.locus().name());
        for (int i = 0; i < needed.length; i++) {
            if (i == row.current()) continue;
            int need = BodAddonConfig.sketchbookBond(rarityOf(pool, row.options().get(i)));
            if (need * 10 > bond) needed[i] = need;
        }
        return needed;
    }

    /** Index into {@link #RARITY_ORDER} of the lowest tier that lists the option; anything outside the known tiers counts as common. */
    private static int rarityOf(Map<String, List<ResourceLocation>> pool, ResourceLocation option) {
        if (pool == null) return 0;
        for (int i = 0; i < RARITY_ORDER.length; i++) {
            for (Map.Entry<String, List<ResourceLocation>> tier : pool.entrySet()) {   // the pools name their tiers in lower case
                if (tier.getKey().equalsIgnoreCase(RARITY_ORDER[i]) && tier.getValue().contains(option)) return i;
            }
        }
        return 0;
    }

    /** The smallest bond (0 to 100) that would unlock something, or 0 when nothing in these rows is locked. */
    public static int nextUnlock(VariantRow[] rows) {
        int next = 0;
        for (VariantRow row : rows) {
            for (int need : row.bondNeeded()) {
                if (need > 0 && (next == 0 || need < next)) next = need;
            }
        }
        return next;
    }

    /** Which rarity tier (1 uncommon, 2 rare, 3 very rare) asks for exactly this bond, or 0. */
    public static int tierFor(int need) {
        for (int tier = 1; tier <= 3; tier++) {
            if (BodAddonConfig.sketchbookBond(tier) == need) return tier;
        }
        return 0;
    }

    /** Every row's showing palette. */
    public static List<Look> snapshot(DragonBase d) {
        List<Look> looks = new ArrayList<>();
        for (Row row : rowsOf(d)) looks.add(new Look(row.locus().name(), row.slot(), row.options().get(row.current())));
        return looks;
    }

    /** Everything the dragon's look is made of, hidden palettes included: what Revert puts back. */
    static CompoundTag saveDraws(DragonBase d) {
        return d.componentRegistry.get(GenotypeComponent.class).getPaletteDraws().toNBT();
    }

    /** Puts an earlier look back whatever the bond is: the dragon was already wearing it. */
    static void restoreDraws(DragonBase d, CompoundTag draws) {
        d.setGenotypeAndDraws(d.getGenotype(), PaletteDraws.fromNBT(draws));
    }

    /** Applies a saved look. Parts the bond has not unlocked are counted instead of applied. Returns {applied, locked}. */
    static int[] paste(DragonBase d, List<Look> looks, int bond) {
        int applied = 0;
        int locked = 0;
        for (Look look : looks) {
            for (Row row : rowsOf(d)) {
                if (!matches(row, look) || row.options().get(row.current()).equals(look.palette())) continue;
                if (bondNeeded(d.speciesId(), row, bond)[row.options().indexOf(look.palette())] > 0) locked++;
                else if (apply(d, row, look.palette())) applied++;
            }
        }
        return new int[] {applied, locked};
    }

    private static boolean matches(Row row, Look look) {
        return row.locus().name().equals(look.locus()) && row.slot() == look.slot() && row.options().contains(look.palette());
    }

    public static void set(DragonBase d, int rowIndex, int option) {
        List<Row> rows = rowsOf(d);
        if (rowIndex < 0 || rowIndex >= rows.size()) return;
        Row row = rows.get(rowIndex);
        if (option < 0 || option >= row.options().size()) return;
        apply(d, row, row.options().get(option));
    }

    /** The sketchbook's edit: refused unless the owner's {@code bond} (0 to 1000) unlocks the option's rarity. */
    static boolean set(DragonBase d, String locus, int slot, ResourceLocation choice, int bond) {
        for (Row row : rowsOf(d)) {
            if (row.locus().name().equals(locus) && row.slot() == slot && row.options().contains(choice)) {
                if (bondNeeded(d.speciesId(), row, bond)[row.options().indexOf(choice)] > 0) return false;
                return apply(d, row, choice);
            }
        }
        return false;
    }

    private static boolean apply(DragonBase d, Row row, ResourceLocation choice) {
        GenotypeComponent component = d.componentRegistry.get(GenotypeComponent.class);
        if (component == null || component.getPaletteDraws() == null) return false;

        PaletteDraws draws = component.getPaletteDraws();
        if (row.locus().getCategory() == Locus.LocusCategory.COLOR) {
            draws.setColorDraw(row.locus(), row.slot(), choice, choice);
        } else {
            draws.setStructureDraw(row.locus(), row.slot(), choice, choice, null);
        }
        d.setGenotypeAndDraws(d.getGenotype(), draws);   // re-applies and re-syncs the look to clients
        return true;
    }

    /**
     * A dragon saved before the engine stored palette draws has a genotype but no draws, so there is nothing to edit
     * and nothing to save an edit into. Roll draws for it once (server side only; they sync to clients and are saved
     * with the dragon from then on), keeping its genotype untouched.
     */
    private static void ensureDraws(DragonBase d, GenotypeComponent component) {
        if (component == null || component.getPaletteDraws() != null || !d.hasGenotype() || d.level().isClientSide) return;
        try {
            SpeciesGeneticsConfig config = SpeciesGeneticsConfigRegistry.getConfig(d.speciesId());
            PaletteDraws rolled = new GeneticsSpawner(d.getRandom()).generateWildGenotype(config, d.speciesId()).paletteDraws;
            d.setGenotypeAndDraws(d.getGenotype(), rolled);
        } catch (RuntimeException ex) {
            BodAddon.LOGGER.warn("Could not create palette draws for {}: {}", d, ex.toString());
        }
    }

    private static List<Row> rowsOf(DragonBase d) {
        List<Row> rows = new ArrayList<>();
        GenotypeComponent component = d.componentRegistry.get(GenotypeComponent.class);
        ensureDraws(d, component);
        if (component == null || !d.hasGenotype() || component.getPaletteDraws() == null) return rows;
        try {
            PaletteDraws draws = component.getPaletteDraws();
            for (Locus locus : Locus.values()) {
                Locus.LocusCategory cat = locus.getCategory();
                if (cat != Locus.LocusCategory.COLOR && cat != Locus.LocusCategory.STRUCTURE) continue;
                List<ResourceLocation> options = options(d.speciesId(), locus);
                if (options.size() < 2) continue;
                List<Integer> slots = new ArrayList<>();
                for (int slot = 0; slot < MAX_SLOTS; slot++) {
                    if (draws.getC1(locus, slot) != null || draws.getC2(locus, slot) != null) slots.add(slot);
                }
                for (int slot : slots) {
                    ResourceLocation shown = shown(draws, locus, slot);
                    List<ResourceLocation> offered = options;
                    if (!options.contains(shown)) {
                        // Worn but not in the species' pool, such as Beyond the Bond's albino palettes: offered to this dragon only.
                        offered = new ArrayList<>(options);
                        offered.add(shown);
                    }
                    rows.add(new Row(locus, slot, slots.size(), offered, offered.indexOf(shown)));
                }
            }
        } catch (RuntimeException ex) {
            rows.clear();
        }
        return rows;
    }

    private static List<ResourceLocation> options(String species, Locus locus) {
        Map<String, List<ResourceLocation>> pool = PalettePoolRegistry.getPoolMap(species, locus.name());
        if (pool == null) return List.of();
        Set<ResourceLocation> out = new LinkedHashSet<>();
        for (String rarity : RARITY_ORDER) {
            List<ResourceLocation> tier = pool.get(rarity);
            if (tier != null) out.addAll(tier);
        }
        pool.values().forEach(out::addAll);   // any tier names outside the usual four
        return new ArrayList<>(out);
    }

    /** The draw that is actually showing: the first parent that is not dormant, else whatever is there. */
    private static ResourceLocation shown(PaletteDraws draws, Locus locus, int slot) {
        for (String parent : PARENTS) {
            ResourceLocation rl = draws.getColorDraw(locus, slot, parent);
            if (rl != null && !draws.isDormant(locus, slot, parent)) return rl;
        }
        return draws.getC1(locus, slot) != null ? draws.getC1(locus, slot) : draws.getC2(locus, slot);
    }

    /** Last path segment without a ".png" extension; the pools hold full texture paths. */
    private static String baseName(ResourceLocation rl) {
        String name = rl.getPath().substring(rl.getPath().lastIndexOf('/') + 1);
        return name.endsWith(".png") ? name.substring(0, name.length() - 4) : name;
    }

    /** "bookofdragons:textures/entity/genetics/nightfury/d_dorsal_spots.png" becomes "Dorsal spots"; a leading one-letter locus tag is dropped. */
    static String prettify(ResourceLocation rl) {
        String name = baseName(rl);
        if (name.equals(BLANK)) return "None";
        if (name.length() > 2 && name.charAt(1) == '_') name = name.substring(2);
        name = name.replace('_', ' ');
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }
}
