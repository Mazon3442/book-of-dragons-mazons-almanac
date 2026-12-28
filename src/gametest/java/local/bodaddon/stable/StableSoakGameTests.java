package local.bodaddon.stable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;

import com.mojang.authlib.GameProfile;
import local.bodaddon.BodAddon;
import local.bodaddon.ModBlocks;
import local.bodaddon.Safeguard;
import local.bodaddon.dragon.MindRepair;
import local.bodaddon.trough.FeedingTroughBlock;
import local.bodaddon.trough.FeedingTroughBlockEntity;
import net.magister.bookofdragons.entity.ModEntities;
import local.bodaddon.dragon.Dragons;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.magister.liberanimalium.chassis.component.command.Stance;
import net.magister.liberanimalium.fauna.drive.SurvivalTuning;
import net.magister.liberanimalium.fauna.identity.Trait;
import net.magister.liberanimalium.roost.RoostBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A long soak, run on its own with {@code gradlew runStableSoak}: dragons held by a stable, against the same kind of dragon
 * assigned to a roost with no Stable Sign and told to stay, over several in-game days at full speed. The stable must leave its
 * dragons no worse off than the matching dragon: no broken (NaN) values in their minds, never exhausted, no more hunger, no
 * more fear of their owner, and no attacks on their owner. Every sample is written to run/soak/stable-soak-*.csv.
 */
@GameTestHolder("bodaddonsoak")
@PrefixGameTestTemplate(false)
public final class StableSoakGameTests {
    private static final int DAY = 24000;
    private static final int SAMPLE = 100;
    private static final float EXHAUSTED = 0.75F;
    /** Ticks during which the old bug is brought back, in the test that checks the repair. */
    private static final int OLD_BUG_TICKS = 3000;
    /** The prey line of the most aggressive dragon: hunger past it makes any dragon see people as prey. */
    private static final float LOWEST_PREY_LINE = 0.3F;

    /** One way of playing with a stable. */
    private record Scenario(String label, double ownerGap, boolean oldBug, boolean realHunger, boolean trough, int days) {}

    /** Owners far away, as when a player leaves the stable to its dragons. Food is kept topped up: sleep only. */
    @GameTest(template = "empty", timeoutTicks = 2 * DAY + 4000, batch = "soak_owner_away")
    public static void stableDragonsSleepWhileTheirOwnersAreAway(GameTestHelper helper) {
        soak(helper, new Scenario("away", -1, false, false, false, 2));
    }

    /** Each owner standing a few blocks from its dragon the whole time, as when a player works around the stable. */
    @GameTest(template = "empty", timeoutTicks = 2 * DAY + 4000, batch = "soak_owner_near")
    public static void stableDragonsSleepAndKeepTrustWithTheirOwnersNearby(GameTestHelper helper) {
        soak(helper, new Scenario("near", 3, false, false, false, 2));
    }

    /**
     * The bug from before 0.6.3 brought back on purpose: for the first few minutes the stable dragons are let go the old way,
     * which puts NaN into their minds while their owners stand nearby. The repair must find and mend them, and by the second day
     * they must sleep and stay clear of exhaustion again.
     */
    @GameTest(template = "empty", timeoutTicks = 2 * DAY + 4000, batch = "soak_old_bug_mended")
    public static void dragonsBrokenByTheOldStableAreMendedAndSleepAgain(GameTestHelper helper) {
        soak(helper, new Scenario("mended", 3, true, false, false, 2));
    }

    /** Real hunger, a stocked trough (linked to the stable for the stable dragon), owners nearby, three days. */
    @GameTest(template = "empty", timeoutTicks = 3 * DAY + 4000, batch = "soak_hunger_trough")
    public static void stableDragonsStayFedFromTheirTroughWithTheirOwnersNearby(GameTestHelper helper) {
        soak(helper, new Scenario("hunger-trough", 3, false, true, true, 3));
    }

    /** Real hunger and no food at all, owners nearby, three days: the stable must make nothing worse than staying does. */
    @GameTest(template = "empty", timeoutTicks = 3 * DAY + 4000, batch = "soak_hunger_none")
    public static void stableDragonsWithoutFoodFareNoWorseThanDragonsThatOnlyStay(GameTestHelper helper) {
        soak(helper, new Scenario("hunger-none", 3, false, true, false, 3));
    }

    /** One dragon under watch. */
    private static final class Subject {
        final String name;
        final FaunaCreature dragon;
        final ServerPlayer owner;
        final boolean stable;
        final Vec3 post;
        final float preyLine;
        float maxFatigue, maxFear, maxAnger, minFood = 100;
        int samples, asleep, exhausted, held, resting, nans, pastPreyLine, pastLowestLine, targetedOwner, hurtOwner;
        int lateSamples, lateExhausted, lateAsleep, lateNans;
        boolean sawBroken;
        double farthest;

        Subject(String name, FaunaCreature dragon, ServerPlayer owner, boolean stable) {
            this.name = name;
            this.dragon = dragon;
            this.owner = owner;
            this.stable = stable;
            this.post = dragon.position();
            this.preyLine = SurvivalTuning.preyLine(Dragons.mind(dragon).temper().get(Trait.AGGRESSION));
        }
    }

    private static void soak(GameTestHelper helper, Scenario scenario) {
        String part = System.getProperty("bodaddon.soak");
        if (part != null && !List.of(part.split(",")).contains(scenario.label())) {
            helper.succeed();   // another part of the split soak runs this one
            return;
        }
        System.out.println("Soak scenario started: " + scenario.label());
        var level = helper.getLevel();
        int ticks = scenario.days() * DAY;
        List<Subject> subjects = new ArrayList<>();
        List<BlockPos> signs = new ArrayList<>();
        List<ChunkPos> chunks = new ArrayList<>();
        int x = 4;
        for (Supplier<? extends EntityType<? extends FaunaCreature>> type : List.<Supplier<? extends EntityType<? extends FaunaCreature>>>of(
                ModEntities.TERRIBLE_TERROR::get, ModEntities.MONSTROUSNIGHTMARE::get)) {
            for (boolean stable : new boolean[] {true, false}) {
                subjects.add(subject(helper, type.get(), new BlockPos(x, 2, 4), stable, scenario, signs, chunks));
                x += 64;
            }
        }
        List<String> rows = new ArrayList<>();
        rows.add("tick,dragon,stable,fatigue,asleep,held,resting,compliance,food,distance,fear_owner,anger_owner,like_owner,familiarity_owner,bond_owner,target_owner");
        // The repair would mend NaN as it appears; switched off, any NaN the stable makes shows up here.
        Safeguard.resetForTests();
        Safeguard.disable(Safeguard.Feature.MIND_REPAIR, "the stable soak test observes dragons before repair");
        level.getServer().tickRateManager().requestGameToSprint(ticks + 2000);
        long morning = 1000;
        helper.onEachTick(() -> {
            long t = helper.getTick();
            level.setDayTime(morning + t);
            if (scenario.oldBug() && t == OLD_BUG_TICKS) {
                // Whether the old release also reached long-term memory depends on the timing of social updates.
                // Reproduce the damaged save explicitly so every species has to recover its owner opinion too.
                for (Subject s : subjects) if (s.stable) {
                    var mind = Dragons.mind(s.dragon);
                    var saved = new net.minecraft.nbt.CompoundTag();
                    mind.save(saved);
                    // The engine may have put the owner's row away in long-term memory, or not have opened one yet.
                    var recent = saved.getList("Social", 10);
                    var rowsOfMemory = new ArrayList<net.minecraft.nbt.Tag>(recent);
                    rowsOfMemory.addAll(saved.getList("SocialKept", 10));
                    rowsOfMemory.removeIf(row -> !((net.minecraft.nbt.CompoundTag) row).getUUID("Id").equals(s.owner.getUUID()));
                    if (rowsOfMemory.isEmpty()) {
                        var row = new net.minecraft.nbt.CompoundTag();
                        row.putUUID("Id", s.owner.getUUID());
                        recent.add(row);
                        saved.put("Social", recent);
                        rowsOfMemory.add(row);
                    }
                    for (var tag : rowsOfMemory) {
                        var row = (net.minecraft.nbt.CompoundTag) tag;
                        row.putFloat("L", Float.NaN);
                        row.putFloat("F", Float.NaN);
                        row.putFloat("A", Float.NaN);
                    }
                    mind.load(saved);
                }
                Safeguard.resetForTests();
            }
            for (Subject s : subjects) {
                if (s.dragon.getTarget() == s.owner) s.targetedOwner++;
                if (s.owner.getHealth() < s.owner.getMaxHealth()) {
                    s.hurtOwner++;
                    s.owner.setHealth(s.owner.getMaxHealth());
                }
            }
            if (scenario.oldBug() && t < OLD_BUG_TICKS && t % 20 == 0) {
                for (Subject s : subjects) if (s.stable) Dragons.mind(s.dragon).forceComply(Float.NaN);
            }
            if (t % SAMPLE != 0) return;
            for (Subject s : subjects) {
                FaunaCreature d = s.dragon;
                if (!d.isAlive()) {
                    helper.fail(s.name + " died at tick " + t);
                    return;
                }
                if (!scenario.realHunger()) Dragons.needs(d).setFoodLevel(100);
                if (scenario.ownerGap() > 0) s.owner.teleportTo(s.post.x + scenario.ownerGap(), s.post.y, s.post.z);
                boolean targeting = d.getTarget() == s.owner;
                float fatigue = Dragons.mind(d).reservoirs().fatigue();
                int food = Dragons.needs(d).getFoodLevel();
                var data = d.getPersistentData();
                boolean held = data.getBoolean("bodaddon_stable_held"), resting = data.getBoolean("bodaddon_stable_resting");
                var opinion = Dragons.mind(d).knowledge().social().remembered(s.owner.getUUID());
                boolean broken = MindRepair.broken(d);
                s.samples++;
                if (broken) {
                    s.nans++;
                    if (!Float.isFinite(opinion.fear()) || !Float.isFinite(opinion.anger()) || !Float.isFinite(opinion.like()))
                        s.sawBroken = true;
                }
                if (t >= ticks / 2) {
                    s.lateSamples++;
                    if (fatigue >= EXHAUSTED) s.lateExhausted++;
                    if (Dragons.asleep(d)) s.lateAsleep++;
                    if (broken) s.lateNans++;
                }
                s.maxFatigue = Math.max(s.maxFatigue, fatigue);
                s.maxFear = Math.max(s.maxFear, opinion.fear());
                s.maxAnger = Math.max(s.maxAnger, opinion.anger());
                s.minFood = Math.min(s.minFood, food);
                s.farthest = Math.max(s.farthest, d.position().distanceTo(s.post));
                if (Dragons.hungerLevel(d) >= s.preyLine) s.pastPreyLine++;
                if (Dragons.hungerLevel(d) >= LOWEST_PREY_LINE) s.pastLowestLine++;
                if (Dragons.asleep(d)) s.asleep++;
                if (fatigue >= EXHAUSTED) s.exhausted++;
                if (held) s.held++;
                if (resting) s.resting++;
                rows.add(String.format("%d,%s,%b,%.3f,%b,%b,%b,%.3f,%d,%.1f,%.3f,%.3f,%.3f,%.3f,%.1f,%b", t, s.name, s.stable, fatigue, Dragons.asleep(d), held,
                    resting, Dragons.mind(d).knowledge().obedience().compliance(), food, d.position().distanceTo(s.post),
                    opinion.fear(), opinion.anger(), opinion.like(), opinion.familiarity(), opinion.bond(), targeting));
            }
            if (t < ticks) return;
            level.getServer().tickRateManager().stopSprinting();
            PlateData plates = PlateData.get(level);
            signs.forEach(plates::removeSign);
            try {
                Files.write(Path.of("stable-soak-" + scenario.label() + ".csv"), rows);
            } catch (IOException ex) {
                BodAddon.LOGGER.warn("Could not write the soak samples", ex);
            }
            for (Subject s : subjects) {
                String line = String.format("%s, %s: max sleep debt %.2f, asleep %d%%, exhausted %d%%, held %d%%, let go %d%%, lowest food %.0f, "
                        + "past own prey line (%.2f) %d%%, past 0.3 %d%%, max fear of owner %.2f, max anger %.2f, targeted owner %d, hurt owner %d, NaN samples %d, farthest %.1f",
                    scenario.label(), s.name, s.maxFatigue, pct(s.asleep, s.samples), pct(s.exhausted, s.samples), pct(s.held, s.samples),
                    pct(s.resting, s.samples), s.minFood, s.preyLine, pct(s.pastPreyLine, s.samples), pct(s.pastLowestLine, s.samples), s.maxFear, s.maxAnger, s.targetedOwner,
                    s.hurtOwner, s.nans, s.farthest);
                if (scenario.oldBug()) line += String.format(", second half: exhausted %d%%, asleep %d%%, broken samples %d",
                    pct(s.lateExhausted, s.lateSamples), pct(s.lateAsleep, s.lateSamples), s.lateNans);
                BodAddon.LOGGER.info("[stable soak] {}", line);
            }
            String failure = verdict(scenario, subjects);
            for (Subject s : subjects) {
                s.dragon.discard();
                s.owner.discard();
            }
            chunks.forEach(c -> level.setChunkForced(c.x, c.z, false));
            if (failure != null) helper.fail(scenario.label() + ": " + failure);
            else helper.succeed();
        });
    }

    private static int pct(int part, int whole) {
        return whole == 0 ? 0 : 100 * part / whole;
    }

    /** Why the scenario failed, or null. Subjects come in pairs: the stable dragon, then the matching one that only stays. */
    private static String verdict(Scenario scenario, List<Subject> subjects) {
        for (int i = 0; i < subjects.size(); i += 2) {
            Subject stable = subjects.get(i), control = subjects.get(i + 1);
            if (scenario.oldBug()) {
                if (!stable.sawBroken) return "The old bug could not be brought back, so the repair went untested";
                if (stable.lateNans > 0) return "A broken dragon was not mended";
                if (stable.lateExhausted > 0) return "A mended dragon was still exhausted later on";
                if (stable.lateAsleep == 0) return "A mended dragon never slept later on";
                continue;
            }
            if (stable.nans > 0 || control.nans > 0) return "A dragon's mind held NaN";
            if (stable.held == 0 || stable.resting == 0) return "The sign never completed a hold and release";
            if (stable.exhausted > 0) return "A stable dragon became exhausted";
            if (stable.asleep == 0) return "A stable dragon never slept";
            if (stable.maxFear > control.maxFear + 0.1F) return "A stable dragon grew more afraid of its owner than one that only stays";
            if (stable.maxAnger > control.maxAnger + 0.1F) return "A stable dragon grew angrier at its owner than one that only stays";
            if (stable.hurtOwner > control.hurtOwner || stable.targetedOwner > control.targetedOwner) return "A stable dragon went for its owner more than one that only stays";
            if (scenario.trough() && stable.pastPreyLine > 0) return "A stable dragon with a stocked trough grew hungry enough to hunt";
            // Each dragon's own prey line depends on its random temper, so the pair is compared against the same line.
            if (scenario.realHunger() && (stable.pastLowestLine > control.pastLowestLine + stable.samples / 20 || stable.minFood < control.minFood - 5))
                return "A stable dragon went hungrier than one that only stays";
        }
        return null;
    }

    /** A player standing in the level whose connection drops every packet, so the engine sees and remembers it like any owner. */
    private static ServerPlayer owner(ServerLevel level) {
        ServerPlayer player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "SoakOwner"),
            ClientInformation.createDefault());
        player.connection = new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), player,
            CommonListenerCookie.createInitial(player.getGameProfile(), false)) {
            @Override public void send(Packet<?> packet) {}
            @Override public void send(Packet<?> packet, net.minecraft.network.PacketSendListener listener) {}
        };
        player.setGameMode(GameType.SURVIVAL);
        level.addNewPlayer(player);
        return player;
    }

    /**
     * A tamed dragon told to stay and assigned to its own roost, with a Stable Sign linked to the roost if {@code stable}, its owner
     * nearby or far away, and a stocked Feeding Trough if the scenario has one (linked to the stable for the stable dragon).
     */
    private static Subject subject(GameTestHelper helper, EntityType<? extends FaunaCreature> type, BlockPos at, boolean stable, Scenario scenario,
                                   List<BlockPos> signs, List<ChunkPos> chunks) {
        var level = helper.getLevel();
        // With no player around, the game would unload these chunks and the dragon with them.
        BlockPos centre = helper.absolutePos(at);
        for (int cx = (centre.getX() - 8) >> 4; cx <= (centre.getX() + 12) >> 4; cx++) {
            for (int cz = (centre.getZ() - 8) >> 4; cz <= (centre.getZ() + 12) >> 4; cz++) {
                level.setChunkForced(cx, cz, true);
                chunks.add(new ChunkPos(cx, cz));
            }
        }
        // Each dragon gets its own floor with open air above, far from the others, so they never meet.
        for (int dx = -6; dx <= 10; dx++) {
            for (int dz = -6; dz <= 10; dz++) {
                BlockPos floor = helper.absolutePos(at.offset(dx, -1, dz));
                level.setBlock(floor, Blocks.STONE.defaultBlockState(), 3);
                for (int dy = 1; dy <= 6; dy++) level.setBlock(floor.above(dy), Blocks.AIR.defaultBlockState(), 3);
            }
        }
        BlockPos roost = helper.absolutePos(at.offset(4, 0, 0));
        level.setBlock(roost, BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("bookofdragons", "roost_controller"))
            .defaultBlockState(), 3);
        ServerPlayer owner = owner(level);
        Vec3 spot = centre.getBottomCenter();
        if (scenario.ownerGap() > 0) owner.teleportTo(spot.x + scenario.ownerGap(), spot.y, spot.z);
        else owner.teleportTo(spot.x, spot.y + 200, spot.z + 2000);
        FaunaCreature dragon = helper.spawn(type, at);
        Dragons.adopt(dragon, owner.getUUID());
        Dragons.needs(dragon).setFoodLevel(100);
        var roostEntity = (RoostBlockEntity) level.getBlockEntity(roost);
        roostEntity.setPlacedBy(owner.getUUID());
        if (roostEntity.assign(dragon) != null) throw new IllegalStateException("Could not assign the dragon to its roost");
        net.magister.liberanimalium.body.keeping.Orders.of(dragon).setCommandForced(Stance.STAY, Stance.STAY.defaultModifier());
        if (stable) {
            BlockPos sign = helper.absolutePos(at.offset(0, 0, 4));
            level.setBlock(sign.below(), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(sign, ModBlocks.STABLE_SIGN.get().defaultBlockState().setValue(StableSignBlock.MOUNT, StableSignBlock.Mount.FLOOR), 3);
            PlateData.get(level).put(sign, roost);
            signs.add(sign);
        }
        if (scenario.trough()) {
            BlockPos foot = helper.absolutePos(at.offset(-4, 0, 0));
            Direction facing = Direction.NORTH;
            var base = ModBlocks.FEEDING_TROUGH.get().defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, facing);
            level.setBlock(foot, base, 3);
            level.setBlock(foot.relative(facing.getClockWise()), base.setValue(FeedingTroughBlock.PART, BedPart.HEAD), 3);
            var trough = (FeedingTroughBlockEntity) level.getBlockEntity(foot);
            var food = Stream.of(Items.COD, Items.SALMON, Items.BEEF, Items.COOKED_BEEF, Items.COOKED_COD, Items.MUTTON, Items.CHICKEN, Items.PORKCHOP)
                .filter(item -> dragon.isFood(new ItemStack(item))).findFirst().orElseThrow();
            for (int slot = 0; slot < Math.min(4, trough.getContainerSize()); slot++) trough.setItem(slot, new ItemStack(food, 64));
            if (stable) trough.linkStable(roost);
        }
        String name = BuiltInRegistries.ENTITY_TYPE.getKey(type).getPath() + (stable ? " (stable)" : " (stay only)");
        return new Subject(name, dragon, owner, stable);
    }
}
