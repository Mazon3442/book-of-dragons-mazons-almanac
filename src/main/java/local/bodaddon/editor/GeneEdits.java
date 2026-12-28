package local.bodaddon.editor;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import local.bodaddon.BodAddonConfig;
import local.bodaddon.dragon.Dragons;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.magister.liberanimalium.body.physics.PhysicsSheet;
import net.magister.liberanimalium.body.stats.FaunaStatResolver;
import net.magister.liberanimalium.body.stats.FaunaStatSheet;
import net.magister.liberanimalium.body.stats.PrimaryAttribute;
import net.magister.liberanimalium.body.stats.Stats;
import net.magister.liberanimalium.genetics.Allele;
import net.magister.liberanimalium.genetics.Genotype;
import net.magister.liberanimalium.genetics.Locus;
import net.magister.liberanimalium.genetics.config.SpeciesGeneticsConfig;
import net.magister.liberanimalium.genetics.config.SpeciesGeneticsConfigRegistry;

/**
 * Gene-level edits. Max health comes from the CON attribute: a pair of alleles CON1..CON10 whose dominance values
 * average into a 0-100 score (FaunaStatResolver.resolveScore), and the species turns that score into health, from its
 * lowest at 0 to its highest at 100, so every allele combination is a valid dragon. Each combination is one slider step.
 */
public final class GeneEdits {
    /** Max health for each allowed CON combination, lowest first, plus which one the dragon has now. */
    public record HealthSteps(float[] health, int current) {
        public static final HealthSteps NONE = new HealthSteps(new float[0], 0);
    }

    private GeneEdits() {}

    /** CON allele dominance sums, 2..20 (higher sum = lower score = less health). */
    private static int scoreOf(int sum) {
        return Math.round((10.0F - sum / 2.0F) / 9.0F * 100.0F);
    }

    private static Allele con(int dominance) {
        return Allele.of("CON" + dominance, dominance);
    }

    private static List<Integer> allowedSums() {
        List<Integer> sums = new ArrayList<>();
        for (int s = 20; s >= 2; s--) sums.add(s);              // ascending score, lowest health first
        return sums;
    }

    private static int currentSum(Genotype g, int pair) {
        Allele fallback = con(5);
        return g.getAllele1Safe(pair, fallback).getDominance() + g.getAllele2Safe(pair, fallback).getDominance();
    }

    public static HealthSteps healthSteps(FaunaCreature d) {
        if (!Dragons.looks(d).hasGenotype()) return HealthSteps.NONE;
        try {
            SpeciesGeneticsConfig cfg = SpeciesGeneticsConfigRegistry.getConfig(Dragons.species(d));
            Genotype g = Dragons.looks(d).genotype();
            int pair = cfg.getPairIndexOffset(Locus.CON);
            int cur = currentSum(g, pair);
            List<Integer> sums = allowedSums();
            PhysicsSheet ps = PhysicsSheet.of(d);
            var weight = ps.weight(Stats.of(d).weightClass());
            var curves = ps.stats().with(Stats.of(d).gameplay().stats());   // the species' own, over the shared ones
            float rating = (float) BodAddonConfig.shift(d, PrimaryAttribute.CON);
            Map<PrimaryAttribute, Integer> raw = FaunaStatResolver.resolveAll(g, cfg);
            float[] hp = new float[sums.size()];
            int current = 0;
            for (int i = 0; i < sums.size(); i++) {
                Map<PrimaryAttribute, Integer> trial = new EnumMap<>(raw);
                trial.put(PrimaryAttribute.CON, scoreOf(sums.get(i)));
                var effective = FaunaStatResolver.effective(trial, 0.0F);
                effective.merge(PrimaryAttribute.CON, rating, (score, points) -> Math.clamp(score + points, 0.0F, 100.0F));
                hp[i] = FaunaStatSheet.compute(effective, curves, ps, weight).health();
                if (sums.get(i) == cur) current = i;
            }
            return new HealthSteps(hp, current);
        } catch (RuntimeException ex) {
            return HealthSteps.NONE;
        }
    }

    /** Applies one of the {@link #healthSteps} to the dragon's genotype and recalculates its stats. */
    public static void setHealthStep(FaunaCreature d, int step) {
        if (!Dragons.looks(d).hasGenotype()) return;
        SpeciesGeneticsConfig cfg = SpeciesGeneticsConfigRegistry.getConfig(Dragons.species(d));
        Genotype g = Dragons.looks(d).genotype();
        int pair = cfg.getPairIndexOffset(Locus.CON);
        List<Integer> sums = allowedSums();
        if (step < 0 || step >= sums.size()) return;
        int sum = sums.get(step);
        int low = Math.max(1, Math.min(10, sum / 2));
        int high = Math.max(1, Math.min(10, sum - low));

        Genotype.Builder b = Genotype.builder();
        for (int i = 0; i < g.getPairCount(); i++) {
            if (i == pair) {
                b.addPair(con(low), con(high));
            } else {
                Allele[] existing = g.getAllelePair(i);
                b.addPair(existing[0], existing[1]);
            }
        }
        float fraction = d.getMaxHealth() > 0 ? d.getHealth() / d.getMaxHealth() : 1.0F;
        Dragons.looks(d).set(b.build(), Dragons.looks(d).draws());
        Dragons.refreshStats(d);
        d.setHealth(Math.max(1.0F, fraction * d.getMaxHealth()));
    }
}
