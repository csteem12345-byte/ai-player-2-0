package com.example.aicompanion.entity;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ai.goal.ActiveTargetGoal;
import net.minecraft.entity.ai.goal.LookAroundGoal;
import net.minecraft.entity.ai.goal.LookAtEntityGoal;
import net.minecraft.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.entity.ai.goal.RevengeGoal;
import net.minecraft.entity.ai.goal.SwimGoal;
import net.minecraft.entity.ai.goal.WanderAroundFarGoal;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.inventory.Inventories;

import java.util.UUID;

public class AutonomousCompanionEntity extends PathAwareEntity {
    private static final Item[][] LOG_TO_PLANKS = {
            {Items.OAK_LOG, Items.OAK_PLANKS},
            {Items.SPRUCE_LOG, Items.SPRUCE_PLANKS},
            {Items.BIRCH_LOG, Items.BIRCH_PLANKS},
            {Items.JUNGLE_LOG, Items.JUNGLE_PLANKS},
            {Items.ACACIA_LOG, Items.ACACIA_PLANKS},
            {Items.DARK_OAK_LOG, Items.DARK_OAK_PLANKS},
            {Items.MANGROVE_LOG, Items.MANGROVE_PLANKS},
            {Items.CHERRY_LOG, Items.CHERRY_PLANKS},
            {Items.CRIMSON_STEM, Items.CRIMSON_PLANKS},
            {Items.WARPED_STEM, Items.WARPED_PLANKS}
    };

    private final SimpleInventory inventory = new SimpleInventory(36);
    private UUID ownerUuid;
    private boolean paused;
    private AiMode aiMode = AiMode.AUTO;
    private int brainCooldown;
    private boolean building;
    private int buildStep;
    private BlockPos buildOrigin = BlockPos.ORIGIN;

    public AutonomousCompanionEntity(EntityType<? extends PathAwareEntity> type, World world) {
        super(type, world);
        this.setPersistent();
        this.setCanPickUpLoot(true);
    }

    public static DefaultAttributeContainer.Builder createAttributes() {
        return MobEntity.createMobAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 24.0)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.31)
                .add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 3.0)
                .add(EntityAttributes.GENERIC_FOLLOW_RANGE, 32.0);
    }

    @Override
    protected void initGoals() {
        this.goalSelector.add(0, new SwimGoal(this));
        this.goalSelector.add(1, new MeleeAttackGoal(this, 1.15, false));
        this.goalSelector.add(4, new WanderAroundFarGoal(this, 1.0));
        this.goalSelector.add(5, new LookAtEntityGoal(this, PlayerEntity.class, 8.0F));
        this.goalSelector.add(6, new LookAroundGoal(this));

        this.targetSelector.add(1, new RevengeGoal(this));
        this.targetSelector.add(2, new ActiveTargetGoal<>(this, HostileEntity.class, true));
    }

    @Override
    public void tick() {
        super.tick();
        if (this.getWorld().isClient || this.isDead() || this.paused) {
            return;
        }

        if (brainCooldown > 0) {
            brainCooldown--;
            return;
        }
        brainCooldown = 20;

        if (!(this.getWorld() instanceof ServerWorld serverWorld)) {
            return;
        }

        // The brain is deliberately split into small, server-safe actions.
        collectNearbyDrops();

        if (building) {
            placeNextShelterBlock(serverWorld);
            return;
        }

        if (aiMode == AiMode.EXPLORE) {
            return; // Vanilla navigation goals keep the companion moving and looking around.
        }

        craftPlanksFromLogs();

        if ((aiMode == AiMode.AUTO || aiMode == AiMode.BUILD) && countBuildingBlocks() >= 25) {
            startShelterBuild(serverWorld);
            if (building) {
                placeNextShelterBlock(serverWorld);
                return;
            }
        }

        if (aiMode == AiMode.AUTO || aiMode == AiMode.GATHER) {
            harvestNearbyLog(serverWorld);
        }
    }

    private void collectNearbyDrops() {
        ItemEntity nearest = this.getWorld().getEntitiesByClass(
                        ItemEntity.class,
                        this.getBoundingBox().expand(8.0),
                        item -> item.isAlive() && !item.getStack().isEmpty()
                ).stream()
                .min((a, b) -> Double.compare(this.squaredDistanceTo(a), this.squaredDistanceTo(b)))
                .orElse(null);

        if (nearest == null) {
            return;
        }
        if (this.squaredDistanceTo(nearest) > 4.0) {
            this.getNavigation().startMovingTo(nearest, 1.15);
            return;
        }

        ItemStack remainder = inventory.addStack(nearest.getStack().copy());
        nearest.setStack(remainder);
        if (remainder.isEmpty()) {
            nearest.discard();
        }
    }

    private void craftPlanksFromLogs() {
        for (int slot = 0; slot < inventory.size(); slot++) {
            ItemStack logStack = inventory.getStack(slot);
            if (logStack.isEmpty()) {
                continue;
            }

            for (Item[] recipe : LOG_TO_PLANKS) {
                if (!logStack.isOf(recipe[0])) {
                    continue;
                }

                // One log becomes four matching planks. Check the free capacity first,
                // so a partially inserted recipe cannot duplicate resources.
                if (hasRoomForFour(recipe[1])) {
                    inventory.addStack(new ItemStack(recipe[1], 4));
                    logStack.decrement(1);
                }
                break;
            }
        }
    }

    private boolean hasRoomForFour(Item item) {
        int freeSpace = 0;
        int maxStack = new ItemStack(item).getMaxCount();
        for (int slot = 0; slot < inventory.size(); slot++) {
            ItemStack existing = inventory.getStack(slot);
            if (existing.isEmpty()) {
                freeSpace += maxStack;
            } else if (existing.isOf(item)) {
                freeSpace += Math.max(0, existing.getMaxCount() - existing.getCount());
            }
            if (freeSpace >= 4) {
                return true;
            }
        }
        return false;
    }

    private void harvestNearbyLog(ServerWorld world) {
        BlockPos here = this.getBlockPos();
        BlockPos closest = null;
        double closestDistance = Double.MAX_VALUE;

        for (int dx = -6; dx <= 6; dx++) {
            for (int dy = -2; dy <= 4; dy++) {
                for (int dz = -6; dz <= 6; dz++) {
                    BlockPos candidate = here.add(dx, dy, dz);
                    if (!world.getBlockState(candidate).isIn(BlockTags.LOGS)) {
                        continue;
                    }
                    double distance = this.squaredDistanceTo(Vec3d.ofCenter(candidate));
                    if (distance < closestDistance) {
                        closestDistance = distance;
                        closest = candidate.toImmutable();
                    }
                }
            }
        }

        if (closest == null) {
            return;
        }
        if (closestDistance > 10.0) {
            this.getNavigation().startMovingTo(
                    closest.getX() + 0.5,
                    closest.getY(),
                    closest.getZ() + 0.5,
                    1.1
            );
            return;
        }

        // This is a basic first-stage gather action; later versions can add tool durability
        // and the full mining/crafting progression.
        world.breakBlock(closest, true, this);
    }

    private int countBuildingBlocks() {
        int total = 0;
        for (int slot = 0; slot < inventory.size(); slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (!stack.isEmpty() && Block.getBlockFromItem(stack.getItem()) != Blocks.AIR) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private void startShelterBuild(ServerWorld world) {
        BlockPos ground = this.getBlockPos().down();
        if (world.getBlockState(ground).isAir()) {
            return;
        }
        building = true;
        buildStep = 0;
        buildOrigin = ground.toImmutable();
        this.getNavigation().stop();
    }

    private void placeNextShelterBlock(ServerWorld world) {
        if (buildStep >= 25) {
            building = false;
            this.setCustomName(net.minecraft.text.Text.literal("AI Player"));
            return;
        }

        BlockPos target = shelterPosition(buildStep);
        buildStep++;

        if (!world.isInBuildLimit(target) || !world.getBlockState(target).isReplaceable()) {
            return;
        }

        int slot = findBuildingBlockSlot(world, target);
        if (slot < 0) {
            building = false;
            return;
        }

        ItemStack stack = inventory.getStack(slot);
        Block block = Block.getBlockFromItem(stack.getItem());
        BlockState state = block.getDefaultState();
        if (state.isAir() || !state.isSolidBlock(world, target)) {
            return;
        }

        if (world.setBlockState(target, state, Block.NOTIFY_ALL)) {
            stack.decrement(1);
        }
    }

    private BlockPos shelterPosition(int step) {
        if (step < 16) {
            int layer = 1 + step / 8;
            int around = step % 8;
            int[][] perimeter = {
                    {-1, -1}, {0, -1}, {1, -1}, {1, 0},
                    {1, 1}, {0, 1}, {-1, 1}, {-1, 0}
            };
            return buildOrigin.add(perimeter[around][0], layer, perimeter[around][1]);
        }

        int roofIndex = step - 16;
        int x = (roofIndex % 3) - 1;
        int z = (roofIndex / 3) - 1;
        return buildOrigin.add(x, 3, z);
    }

    private int findBuildingBlockSlot(ServerWorld world, BlockPos target) {
        for (int slot = 0; slot < inventory.size(); slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (stack.isEmpty()) {
                continue;
            }
            Block block = Block.getBlockFromItem(stack.getItem());
            if (block == Blocks.AIR) {
                continue;
            }
            BlockState state = block.getDefaultState();
            if (state.isSolidBlock(world, target)) {
                return slot;
            }
        }
        return -1;
    }

    public void setOwner(PlayerEntity owner) {
        this.ownerUuid = owner.getUuid();
    }

    public boolean isOwnedBy(PlayerEntity player) {
        return ownerUuid != null && ownerUuid.equals(player.getUuid());
    }

    public void setPaused(boolean paused) {
        this.paused = paused;
        if (paused) {
            this.getNavigation().stop();
        }
    }

    public boolean isPaused() {
        return paused;
    }

    public void setAiMode(AiMode mode) {
        this.aiMode = mode;
        if (mode == AiMode.BUILD) {
            this.building = false;
        }
    }

    public AiMode getAiMode() {
        return aiMode;
    }

    public int getStoredItemCount() {
        int count = 0;
        for (int slot = 0; slot < inventory.size(); slot++) {
            count += inventory.getStack(slot).getCount();
        }
        return count;
    }

    @Override
    public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);
        if (ownerUuid != null) {
            nbt.putUuid("Owner", ownerUuid);
        }
        nbt.putBoolean("Paused", paused);
        nbt.putString("AiMode", aiMode.name());
        nbt.putBoolean("Building", building);
        nbt.putInt("BuildStep", buildStep);
        nbt.putLong("BuildOrigin", buildOrigin.asLong());
        Inventories.writeNbt(nbt, inventory.getHeldStacks(), this.getWorld().getRegistryManager());
    }

    @Override
    public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);
        if (nbt.containsUuid("Owner")) {
            ownerUuid = nbt.getUuid("Owner");
        }
        paused = nbt.getBoolean("Paused");
        if (nbt.contains("AiMode")) {
            try {
                aiMode = AiMode.valueOf(nbt.getString("AiMode"));
            } catch (IllegalArgumentException ignored) {
                aiMode = AiMode.AUTO;
            }
        }
        building = nbt.getBoolean("Building");
        buildStep = nbt.getInt("BuildStep");
        buildOrigin = BlockPos.fromLong(nbt.getLong("BuildOrigin"));
        Inventories.readNbt(nbt, inventory.getHeldStacks(), this.getWorld().getRegistryManager());
    }

    public enum AiMode {
        AUTO("автономный"),
        EXPLORE("исследование"),
        GATHER("сбор ресурсов"),
        BUILD("строительство");

        private final String displayName;

        AiMode(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }
}
