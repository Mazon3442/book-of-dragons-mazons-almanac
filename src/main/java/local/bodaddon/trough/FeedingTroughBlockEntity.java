package local.bodaddon.trough;

import local.bodaddon.Safeguard;
import local.bodaddon.BodAddonConfig;
import local.bodaddon.ModBlocks;
import local.bodaddon.dragon.DragonFood;
import local.bodaddon.dragon.Dragons;
import net.magister.liberanimalium.chassis.FaunaCreature;
import net.magister.liberanimalium.fauna.api.Order;
import net.magister.liberanimalium.roost.RoostBlockEntity;
import net.magister.liberanimalium.chassis.component.simulation.FaunaNeedsSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A 27-slot food store. For a hungry dragon in reach it sets out food as a lure to walk to and eat; a dragon that
 * ignores it is fed directly after a while.
 *
 * <p>Linked to a stable, it serves only the dragons assigned to that roost.
 */
public class FeedingTroughBlockEntity extends BaseContainerBlockEntity {
    static final int SIZE = 27;
    private static final int CHECK_INTERVAL = 40;
    /** Fed until full: a dragon below this food level (of 100) keeps getting meals. */
    private static final int HUNGRY_BELOW = 100;

    private static final int MAX_STATUS_DRAGONS = 8;

    private static final int LURE_STEP = 10;
    /** After 20 seconds, dragons that ignored the lure are fed directly. */
    private static final int LURE_TICKS = 400;

    private UUID lure;
    /** The roost of the stable this trough serves, or null for an ordinary trough. */
    private BlockPos stableRoost;
    private int lureAge;
    private NonNullList<ItemStack> items = NonNullList.withSize(SIZE, ItemStack.EMPTY);

    public FeedingTroughBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.TROUGH_ENTITY.get(), pos, state);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, FeedingTroughBlockEntity trough) {
        if (!(level instanceof ServerLevel server)) return;
        Safeguard.run(Safeguard.Feature.TROUGH, () -> trough.tick(server, state));
    }

    private void tick(ServerLevel server, BlockState state) {
        long now = server.getGameTime();
        if (lure != null) {
            if (now % LURE_STEP == 0) tickLure(server, state);
        } else if (now % CHECK_INTERVAL == 0 && !isEmpty()) {
            startLure(server, state);
        }
    }

    /** Sets out one food item from a hungry dragon's diet. */
    private void startLure(ServerLevel server, BlockState state) {
        for (FaunaCreature dragon : served(server, state)) {
            if (!hungry(dragon)) continue;
            ItemStack stack = bestFoodFor(dragon);
            if (stack.isEmpty()) continue;
            BlockPos head = worldPosition.relative(state.getValue(HorizontalDirectionalBlock.FACING).getClockWise());
            Vec3 at = worldPosition.getCenter().add(head.getCenter()).scale(0.5);
            ItemEntity lureItem = new ItemEntity(server, at.x, worldPosition.getY() + 1.0, at.z, stack.split(1));
            lureItem.setNeverPickUp();
            lureItem.setDeltaMovement(Vec3.ZERO);
            server.addFreshEntity(lureItem);
            lure = lureItem.getUUID();
            lureAge = 0;
            setChanged();
            return;
        }
    }

    /**
     * Walks the nearest hungry dragon to the lure and has it eat. When time runs out, the food goes back and hungry
     * dragons are fed directly.
     */
    private void tickLure(ServerLevel server, BlockState state) {
        // Entities load after blocks: until then a missing lure is not an eaten one. The trough's halves can be in two
        // chunks.
        BlockPos head = worldPosition.relative(state.getValue(HorizontalDirectionalBlock.FACING).getClockWise());
        if (!server.areEntitiesLoaded(ChunkPos.asLong(worldPosition)) || !server.areEntitiesLoaded(ChunkPos.asLong(head))) return;
        lureAge += LURE_STEP;
        if (!(server.getEntity(lure) instanceof ItemEntity item) || !item.isAlive()) {
            lure = null;
            feedDirect(server, state, true);
            setChanged();
            return;
        }
        FaunaCreature eater = null;
        for (FaunaCreature dragon : served(server, state)) {
            if (Dragons.isEating(dragon)) return;   // somebody is mid-meal: leave it be
            if (hungry(dragon) && mayWalk(dragon) && DragonFood.appeal(dragon, item.getItem()) > 0
                && (eater == null || dragon.distanceToSqr(item) < eater.distanceToSqr(item))) eater = dragon;
        }
        if (eater != null) {
            double dx = eater.getX() - item.getX(), dz = eater.getZ() - item.getZ();
            double reach = eater.getBbWidth() * 0.5 + 2.0;
            // Past the time limit even a dragon in reach is fed directly.
            if (lureAge < LURE_TICKS) {
                if (dx * dx + dz * dz <= reach * reach) {
                    Dragons.startEating(eater, item);
                    return;
                }
                eater.getNavigation().moveTo(item.getX(), item.getY(), item.getZ(), 1.0);
                return;
            }
        }
        ItemStack rest = HopperBlockEntity.addItem(null, this, item.getItem(), null);
        if (!rest.isEmpty()) Containers.dropItemStack(server, item.getX(), item.getY(), item.getZ(), rest);
        item.discard();
        lure = null;
        feedDirect(server, state, false);
        setChanged();
    }

    /** The food set out becomes an ordinary item again, so the player can pick it up. */
    void releaseLure(ServerLevel server) {
        if (lure != null && server.getEntity(lure) instanceof ItemEntity item) item.setNoPickUpDelay();
        lure = null;
    }

    /**
     * Feeds each dragon until it is full, as the next chance is a whole lure away. {@code postedOnly} feeds only those
     * the trough may not walk over.
     */
    private void feedDirect(ServerLevel server, BlockState state, boolean postedOnly) {
        for (FaunaCreature dragon : served(server, state)) {
            if (postedOnly && mayWalk(dragon)) continue;
            FaunaNeedsSystem needs = Dragons.needs(dragon);
            ItemStack shown = ItemStack.EMPTY;
            while (hungry(dragon)) {
                ItemStack food = bestFoodFor(dragon);
                if (food.isEmpty()) break;
                float before = needs.getFoodLevel();
                if (!needs.eat(food)) break;
                shown = food.copyWithCount(1);
                food.shrink(1);   // eat() applies the meal but leaves the stack to the caller, as the dragon's own feeding does
                if (needs.getFoodLevel() <= before) break;   // no gain: do not empty the trough for nothing
            }
            if (shown.isEmpty()) continue;
            server.sendParticles(new ItemParticleOption(ParticleTypes.ITEM, shown), dragon.getX(), dragon.getEyeY(), dragon.getZ(), 8, 0.3, 0.2, 0.3, 0.05);
            server.playSound(null, dragon.blockPosition(), SoundEvents.GENERIC_EAT, SoundSource.NEUTRAL, 0.35F, 1.0F);
        }
    }

    /** What sneak-right-click shows: how full the trough is and how each dragon in reach is doing. */
    public List<Component> status(ServerLevel server) {
        List<Component> lines = new ArrayList<>();
        int used = 0;
        int count = 0;
        for (ItemStack stack : items) {
            if (!stack.isEmpty()) {
                used++;
                count += stack.getCount();
            }
        }
        lines.add(Component.translatable("bodaddon.trough.status.store", used, SIZE, count));
        List<FaunaCreature> dragons = served(server, getBlockState());
        if (stableRoost != null) {
            lines.add(Component.translatable("bodaddon.trough.status.stable", stableRoost.getX(), stableRoost.getY(), stableRoost.getZ()));
        }
        if (dragons.isEmpty()) {
            lines.add(stableRoost != null ? Component.translatable("bodaddon.trough.status.stable_none")
                : Component.translatable("bodaddon.trough.status.none", Math.round(BodAddonConfig.TROUGH_RADIUS.get())));
            return lines;
        }
        lines.add(Component.translatable("bodaddon.trough.status.dragons", dragons.size()));
        for (int i = 0; i < dragons.size() && i < MAX_STATUS_DRAGONS; i++) {
            FaunaCreature dragon = dragons.get(i);
            FaunaNeedsSystem needs = Dragons.needs(dragon);
            if (needs == null) continue;
            long food = Math.round(needs.getFoodLevel());
            String key = needs.getFoodLevel() >= HUNGRY_BELOW ? "full"
                : bestFoodFor(dragon).isEmpty() ? "hungry_nofood" : "hungry_food";
            lines.add(Component.translatable("bodaddon.trough.status.dragon." + key, dragon.getDisplayName(), food));
        }
        if (dragons.size() > MAX_STATUS_DRAGONS) {
            lines.add(Component.translatable("bodaddon.trough.status.more", dragons.size() - MAX_STATUS_DRAGONS));
        }
        return lines;
    }

    /**
     * Only a wild dragon or a tamed one left free to roam, and never one ridden, asleep, down or fighting. The others
     * are fed in place (see feedDirect).
     */
    static boolean mayWalk(FaunaCreature dragon) {
        return !dragon.isVehicle() && !Dragons.asleep(dragon) && !Dragons.incapacitated(dragon) && dragon.getTarget() == null
            && (!dragon.isTame() || Dragons.order(dragon) == Order.FREE);
    }

    private static boolean hungry(FaunaCreature dragon) {
        FaunaNeedsSystem needs = Dragons.needs(dragon);
        return needs != null && !Dragons.isEating(dragon) && needs.getFoodLevel() < HUNGRY_BELOW;
    }

    /**
     * Every dragon in reach, or only the roost's own for a stable's trough. If the roost was broken, the link is
     * dropped.
     */
    List<FaunaCreature> served(ServerLevel server, BlockState state) {
        if (stableRoost == null) return Dragons.in(server, area(state));
        if (!server.isLoaded(stableRoost)) return List.of();
        if (!(server.getBlockEntity(stableRoost) instanceof RoostBlockEntity roost)) {
            stableRoost = null;
            setChanged();
            return Dragons.in(server, area(state));
        }
        double reach = BodAddonConfig.STABLE_RADIUS.get();
        Vec3 center = stableRoost.getCenter();
        return Dragons.in(server, new AABB(stableRoost).inflate(reach),
            dragon -> dragon.isTame() && dragon.distanceToSqr(center) <= reach * reach && roost.root().holds(dragon.getUUID()));
    }

    public void linkStable(BlockPos roost) {
        stableRoost = roost == null ? null : roost.immutable();
        setChanged();
    }

    public BlockPos stableRoost() {
        return stableRoost;
    }

    public int storedCount() {
        int count = 0;
        for (ItemStack stack : items) count += stack.getCount();
        return count;
    }

    private AABB area(BlockState state) {
        BlockPos head = worldPosition.relative(state.getValue(HorizontalDirectionalBlock.FACING).getClockWise());
        return new AABB(worldPosition).minmax(new AABB(head)).inflate(BodAddonConfig.TROUGH_RADIUS.get());
    }

    private ItemStack bestFoodFor(FaunaCreature dragon) {
        return DragonFood.best(dragon, items);
    }

    /** The renderer draws the contents, so every change goes to nearby clients. */
    @Override
    public void setChanged() {
        super.setChanged();
        if (level != null && !level.isClientSide) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) { return saveWithoutMetadata(registries); }
    @Override public Packet<ClientGamePacketListener> getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }

    @Override protected Component getDefaultName() { return Component.translatable("block.bodaddon.feeding_trough"); }
    @Override protected NonNullList<ItemStack> getItems() { return items; }
    @Override protected void setItems(NonNullList<ItemStack> items) { this.items = items; }
    @Override public int getContainerSize() { return SIZE; }

    @Override
    protected AbstractContainerMenu createMenu(int id, Inventory inventory) {
        return ChestMenu.threeRows(id, inventory, this);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, items, registries);
        if (lure != null) {
            tag.putUUID("Lure", lure);
            tag.putInt("LureAge", lureAge);
        }
        if (stableRoost != null) tag.putLong("StableRoost", stableRoost.asLong());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        items = NonNullList.withSize(SIZE, ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag, items, registries);
        lure = tag.hasUUID("Lure") ? tag.getUUID("Lure") : null;
        lureAge = tag.getInt("LureAge");
        stableRoost = tag.contains("StableRoost") ? BlockPos.of(tag.getLong("StableRoost")) : null;
    }
}
