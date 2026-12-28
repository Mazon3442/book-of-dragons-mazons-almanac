package local.bodaddon;

import java.util.Arrays;
import java.util.UUID;

import com.mojang.authlib.GameProfile;
import local.bodaddon.dragon.DragonFriendships;
import local.bodaddon.dragon.MakingPeace;
import local.bodaddon.editor.DragonEditEvents;
import local.bodaddon.editor.DragonEdits;
import local.bodaddon.editor.EditAction;
import local.bodaddon.editor.EditorPayloads;
import local.bodaddon.item.DragonPoulticeItem;
import local.bodaddon.stable.PlateData;
import local.bodaddon.stable.StableEvents;
import net.magister.bookofdragons.entity.ModEntities;
import local.bodaddon.dragon.Dragons;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.magister.liberanimalium.chassis.component.command.Stance;
import net.magister.liberanimalium.fauna.identity.Temper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.effect.MobEffectInstance;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * What players' saves go through: removing the Almanac from a world, and loading a world an older Almanac saved, including saves
 * damaged by old bugs. Either way a dragon must come back tamed, unpinned, with a sane personality and no grudge.
 */
@GameTestHolder("bodaddon")
@PrefixGameTestTemplate(false)
public final class SaveSafetyGameTests {
    /**
     * A dragon held by the Stable Plate, calmed by Dragon Nip, with an edited personality, a poultice running and a friend, is
     * saved and loaded without the Almanac: none of our code runs, and our effects are dropped as Minecraft drops effects whose
     * mod is gone. It must be the owner's ordinary dragon again.
     */
    @GameTest(template = "empty")
    public static void removingTheAlmanacLeavesOrdinaryDragons(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos sign = helper.absolutePos(new BlockPos(4, 2, 4));
        BlockPos roost = sign.offset(3, 0, 0);
        var plates = PlateData.get(level);
        try {
            level.setBlock(roost, BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("bookofdragons", "roost_controller"))
                .defaultBlockState(), 3);
            plates.put(sign, roost);
            FaunaCreature dragon = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 4, 2, 4);
            ServerPlayer owner = creative(helper, dragon);
            Dragons.adopt(dragon, owner.getUUID());
            Dragons.needs(dragon).setFoodLevel(100);
            net.magister.liberanimalium.body.keeping.Orders.of(dragon).setCommandForced(Stance.STAY, Stance.STAY.defaultModifier());
            var roostEntity = (net.magister.liberanimalium.roost.RoostBlockEntity) level.getBlockEntity(roost);
            roostEntity.setPlacedBy(owner.getUUID());
            roostEntity.assign(dragon);
            int bond = Dragons.bond(dragon, owner.getUUID());

            // Everything the Almanac can leave on a dragon.
            runOurChecks(dragon);
            helper.assertTrue(Dragons.mind(dragon).knowledge().obedience().compliance() == 1.0F, "The plate holds the dragon before saving");
            DragonEdits.handle(owner, new EditorPayloads.Act(dragon.getId(), EditAction.SET_TRAIT, 0, 0.0F));
            dragon.addEffect(new MobEffectInstance(ModEffects.CALMED, 20 * 60));
            DragonEdits.applyTraits(dragon);
            dragon.getPersistentData().putInt("bodaddon_poultice_ticks", 1200);
            ListTag friends = new ListTag();
            friends.add(NbtUtils.createUUID(UUID.randomUUID()));
            dragon.getPersistentData().put("bodaddon_friends", friends);

            CompoundTag saved = dragon.saveWithoutId(new CompoundTag());
            int dropped = dropOurEffects(saved);
            helper.assertTrue(dropped > 0, "The test should have put an Almanac effect on the dragon to drop");

            FaunaCreature loaded = ModEntities.TERRIBLE_TERROR.get().create(level);
            loaded.load(saved);
            helper.assertTrue(loaded.isTame() && owner.getUUID().equals(Dragons.ownerId(loaded)), "Still tamed by its owner");
            helper.assertTrue(Dragons.bond(loaded, owner.getUUID()) >= bond, "Bond is kept: " + bond + " -> " + Dragons.bond(loaded, owner.getUUID()));
            var opinion = Dragons.mind(loaded).knowledge().social().remembered(owner.getUUID());
            helper.assertTrue(opinion.anger() <= 0 && opinion.fear() <= 0, "No grudge toward the owner: " + opinion);
            helper.assertTrue(Dragons.mind(loaded).knowledge().obedience().compliance() != 1.0F,
                "Nothing keeps the dragon pinned once the Almanac is gone");
            float[] natural = Temper.of(Dragons.handle(loaded).faunaId(), Dragons.handle(loaded).species()).readings();
            helper.assertTrue(Arrays.equals(Dragons.mind(loaded).temper().readings(), natural),
                "Its own personality comes back: " + Arrays.toString(Dragons.mind(loaded).temper().readings()) + " vs " + Arrays.toString(natural));
            helper.assertTrue(Float.isFinite(loaded.getHealth()) && loaded.getHealth() > 0, "Health is sane: " + loaded.getHealth());
        } finally {
            plates.removeSign(sign);
            Safeguard.resetForTests();
        }
        helper.succeed();
    }

    /**
     * A dragon as 0.4.3 saved it: marked as held by a plate that is no longer around it, with friends, edited traits and a
     * poultice, and a grudge from the old bug. It loads, the Almanac's checks run, and it settles: unpinned, forgiven, tamed.
     */
    @GameTest(template = "empty")
    public static void dragonsFromOlderVersionsLoadAndSettle(GameTestHelper helper) {
        FaunaCreature original = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 2, 2, 2);
        UUID owner = UUID.randomUUID();
        Dragons.adopt(original, owner);
        CompoundTag saved = original.saveWithoutId(new CompoundTag());
        original.discard();

        CompoundTag ours = new CompoundTag();
        ours.putBoolean("bodaddon_stable_held", true);
        ours.putBoolean("bodaddon_stable_resting", true);
        ListTag friends = new ListTag();
        friends.add(NbtUtils.createUUID(UUID.randomUUID()));
        ours.put("bodaddon_friends", friends);
        ListTag traits = new ListTag();
        for (int i = 0; i < 3; i++) traits.add(FloatTag.valueOf(0.25F));
        ours.put("bodaddon_traits", traits);
        ours.putInt("bodaddon_poultice_ticks", 100);
        putOurData(saved, ours);

        FaunaCreature loaded = spawnFrom(helper, saved);
        var social = Dragons.mind(loaded).knowledge().social();
        social.angerTo(owner, 0.8F, social.remembered(owner).ritual());
        runOurChecks(loaded);

        helper.assertTrue(loaded.isTame() && owner.equals(Dragons.ownerId(loaded)), "Still tamed by its owner");
        helper.assertTrue(!StableEvents.wasHeld(loaded.getPersistentData()), "An old held mark with no plate around is cleared");
        helper.assertTrue(Dragons.mind(loaded).knowledge().obedience().compliance() != 1.0F, "Nothing pins it");
        helper.assertTrue(social.remembered(owner).anger() <= 0, "The one-time amnesty forgives the old grudge: " + social.remembered(owner));
        helper.assertTrue(loaded.getPersistentData().getList("bodaddon_friends", Tag.TAG_INT_ARRAY).size() <= 1, "Friends are kept or tidied, never duplicated");
        helper.assertTrue(Math.abs(Dragons.mind(loaded).temper().readings()[0] - 0.25F) < 1.0E-6F, "Saved traits are applied");
        helper.succeed();
    }

    /** Saves damaged by bugs or hand editing: NaN and out-of-range traits, the wrong kinds of tags, negative timers. */
    @GameTest(template = "empty")
    public static void damagedSaveDataIsRepairedNotTrusted(GameTestHelper helper) {
        FaunaCreature original = helper.spawnWithNoFreeWill(ModEntities.TERRIBLE_TERROR.get(), 2, 2, 2);
        Dragons.adopt(original, UUID.randomUUID());
        CompoundTag saved = original.saveWithoutId(new CompoundTag());
        original.discard();

        CompoundTag ours = new CompoundTag();
        ListTag traits = new ListTag();
        for (float v : new float[] {Float.NaN, Float.POSITIVE_INFINITY, -5.0F, 7.0F, Float.NEGATIVE_INFINITY, 0.5F, Float.NaN, 0.5F,
            0.5F, 0.5F, 0.5F, 0.5F, 0.5F, 0.5F, 0.5F, 0.5F, 0.5F, 0.5F, 0.5F, 0.5F}) traits.add(FloatTag.valueOf(v));
        ours.put("bodaddon_traits", traits);
        ours.put("bodaddon_friends", StringTag.valueOf("not a list"));
        ours.putString("bodaddon_stable_held", "yes");
        ours.putInt("bodaddon_poultice_ticks", -40);
        ours.putString("bodaddon_stable_hurt", "yesterday");
        putOurData(saved, ours);

        FaunaCreature loaded = spawnFrom(helper, saved);
        try {
            runOurChecks(loaded);
            float[] temper = Dragons.mind(loaded).temper().readings();
            for (float t : temper) helper.assertTrue(Float.isFinite(t) && t >= 0 && t <= 1, "Every trait stays between 0 and 1: " + Arrays.toString(temper));
            helper.assertTrue(loaded.isTame() && Float.isFinite(loaded.getHealth()), "The dragon is still tamed and healthy");
            for (Safeguard.Feature feature : Safeguard.Feature.values()) {
                helper.assertTrue(Safeguard.isOn(feature), "Damaged data must be handled, not trip the Safeguard: " + feature.label);
            }
        } finally {
            Safeguard.resetForTests();
        }
        helper.succeed();
    }

    /** Runs every per-dragon check the Almanac makes, across a full period of each. */
    private static void runOurChecks(FaunaCreature dragon) {
        for (int i = 0; i < 41; i++) {
            dragon.tickCount++;
            DragonFriendships.onTick(new EntityTickEvent.Pre(dragon));
            StableEvents.onTick(new EntityTickEvent.Post(dragon));
            MakingPeace.onTick(new EntityTickEvent.Post(dragon));
            DragonEditEvents.onTick(new EntityTickEvent.Post(dragon));
            DragonPoulticeItem.onTick(new EntityTickEvent.Post(dragon));
        }
    }

    /** Removes our mod's effects from a saved entity, which is what loading does once their mod is gone. */
    private static int dropOurEffects(CompoundTag saved) {
        int dropped = 0;
        for (String key : new String[] {"active_effects", "ActiveEffects"}) {
            if (!saved.contains(key, Tag.TAG_LIST)) continue;
            ListTag effects = saved.getList(key, Tag.TAG_COMPOUND);
            ListTag kept = new ListTag();
            for (int i = 0; i < effects.size(); i++) {
                CompoundTag effect = effects.getCompound(i);
                if (effect.getString("id").startsWith(BodAddon.MOD_ID + ":")) dropped++;
                else kept.add(effect);
            }
            saved.put(key, kept);
        }
        return dropped;
    }

    /** Puts keys into the entity's persistent data, where NeoForge saves {@code getPersistentData()}. */
    private static void putOurData(CompoundTag saved, CompoundTag ours) {
        CompoundTag data = saved.getCompound("NeoForgeData");
        data.merge(ours);
        saved.put("NeoForgeData", data);
    }

    private static FaunaCreature spawnFrom(GameTestHelper helper, CompoundTag saved) {
        FaunaCreature dragon = ModEntities.TERRIBLE_TERROR.get().create(helper.getLevel());
        dragon.load(saved);
        dragon.setUUID(UUID.randomUUID());
        dragon.moveTo(helper.absoluteVec(new net.minecraft.world.phys.Vec3(2.5, 2, 2.5)));
        dragon.setNoAi(true);
        helper.getLevel().addFreshEntity(dragon);
        return dragon;
    }

    private static ServerPlayer creative(GameTestHelper helper, FaunaCreature dragon) {
        var level = helper.getLevel();
        ServerPlayer player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "SaveSafety"),
            ClientInformation.createDefault()) {
            @Override public boolean isCreative() { return true; }
        };
        player.setPos(dragon.position());
        player.connection = new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), player,
            CommonListenerCookie.createInitial(player.getGameProfile(), false)) {
            @Override public void send(Packet<?> packet) {}
        };
        return player;
    }

    private SaveSafetyGameTests() {}
}
