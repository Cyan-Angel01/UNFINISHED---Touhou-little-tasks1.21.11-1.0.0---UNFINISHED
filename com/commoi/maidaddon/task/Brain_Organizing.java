package com.commoi.maidaddon.task;

import com.commoi.maidaddon.config.MaidAddonConfig;
import com.commoi.maidaddon.task.sort.SortAlgorithm;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.block.BarrelBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.entity.BarrelBlockEntity;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.entity.ai.brain.task.MultiTickTask;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

public class Brain_Organizing extends MultiTickTask<EntityMaid> {
    private static final Map<BlockPos, Long> sortedContainers = new HashMap<>();
    private BlockPos targetContainer = null;
    private int processTicks = 0;

    public Brain_Organizing() {
        super(ImmutableMap.of());
    }

    @Override
    protected boolean shouldRun(ServerWorld world, EntityMaid maid) {
        if (maid.isSitting()) {
            return false;
        } else {
            sortedContainers.entrySet().removeIf(entry -> entry.getValue() < world.getTime());
            this.targetContainer = this.findNearbyContainer(world, maid);
            return this.targetContainer != null;
        }
    }

    @Override
    protected void run(ServerWorld world, EntityMaid maid, long time) {
        this.processTicks = 0;
    }

    @Override
    protected void keepRunning(ServerWorld world, EntityMaid maid, long time) {
        if (this.targetContainer != null) {
            if (maid.squaredDistanceTo(this.targetContainer.toCenterPos()) > 4.0) {
                maid.getNavigation().startMovingTo(
                    this.targetContainer.getX(),
                    this.targetContainer.getY(),
                    this.targetContainer.getZ(),
                    0.7
                );
            } else {
                maid.getNavigation().stop();
                ++this.processTicks;
                maid.getLookControl().lookAt(
                    this.targetContainer.getX(),
                    this.targetContainer.getY(),
                    this.targetContainer.getZ()
                );

                if (this.processTicks == 1) {
                    this.playAnimation(world, this.targetContainer, true);
                }

                if (this.processTicks == MaidAddonConfig.ORGANIZING_ANIMATION_TICKS.get()) {
                    this.getInventory(world, this.targetContainer).ifPresent(this::sortInventory);
                }
            }
        }
    }

    @Override
    protected boolean shouldKeepRunning(ServerWorld world, EntityMaid maid, long time) {
        int animationTicks = MaidAddonConfig.ORGANIZING_ANIMATION_TICKS.get();
        if (this.targetContainer != null && this.processTicks <= animationTicks) {
            return true;
        } else {
            if (this.targetContainer != null) {
                this.playAnimation(world, this.targetContainer, false);
                long cooldownTime = world.getTime() + (long) MaidAddonConfig.ORGANIZING_SORT_COOLDOWN.get();
                sortedContainers.put(this.targetContainer, cooldownTime);
                this.getOtherHalf(world, this.targetContainer)
                    .ifPresent(otherPos -> sortedContainers.put(otherPos, cooldownTime));
            }

            return false;
        }
    }

    private BlockPos findNearbyContainer(ServerWorld world, EntityMaid maid) {
        int range = 8;
        BlockPos maidPos = maid.getBlockPos();
        long currentTime = world.getTime();
        List<? extends String> blacklist = MaidAddonConfig.ORGANIZING_BLACKLIST.get();

        for (BlockPos pos : BlockPos.iterate(maidPos.add(-range, -range, -range), maidPos.add(range, range, range))) {
            if (currentTime >= sortedContainers.getOrDefault(pos, 0L)) {
                BlockEntity be = world.getBlockEntity(pos);
                if (be != null) {
                    Identifier blockId = Registries.BLOCK.getId(be.getCachedState().getBlock());
                    if (!blacklist.contains(blockId.toString())
                        && (be instanceof ChestBlockEntity || be instanceof BarrelBlockEntity)
                        && !this.isContainerInUse(world, pos)) {
                        return pos.toImmutable();
                    }
                }
            }
        }

        return null;
    }

    private boolean isContainerInUse(World world, BlockPos pos) {
        BlockEntity be = world.getBlockEntity(pos);
        if (be instanceof ChestBlockEntity) {
            return ChestBlockEntity.getPlayersLookingInChestCount(world, pos) > 0;
        } else {
            return be instanceof BarrelBlockEntity && be.getCachedState().get(BarrelBlock.OPEN);
        }
    }

    private Optional<Inventory> getInventory(World world, BlockPos pos) {
        BlockEntity be = world.getBlockEntity(pos);
        if (be instanceof ChestBlockEntity) {
            Inventory inv = ChestBlock.getInventory(
                (ChestBlock) be.getCachedState().getBlock(),
                be.getCachedState(),
                world,
                pos,
                true
            );
            return Optional.ofNullable(inv);
        } else {
            return be instanceof BarrelBlockEntity barrel ? Optional.of(barrel) : Optional.empty();
        }
    }

    private Optional<BlockPos> getOtherHalf(World world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        return state.getBlock() instanceof ChestBlock
            ? Optional.of(pos.offset(ChestBlock.getFacing(state)))
            : Optional.empty();
    }

    private void sortInventory(Inventory inv) {
        List<ItemStack> items = new ArrayList<>();

        for (int i = 0; i < inv.size(); ++i) {
            items.add(inv.getStack(i));
            inv.setStack(i, ItemStack.EMPTY);
        }

        items.sort(MaidAddonConfig.ORGANIZING_ALGORITHM.get().getComparator());

        for (ItemStack item : items) {
            if (!item.isEmpty()) {
                for (int i = 0; i < inv.size() && !item.isEmpty(); ++i) {
                    ItemStack existing = inv.getStack(i);
                    if (ItemStack.areItemsAndComponentsEqual(existing, item)
                        && existing.getCount() < existing.getMaxCount()) {
                        int toTransfer = Math.min(item.getCount(), existing.getMaxCount() - existing.getCount());
                        existing.increment(toTransfer);
                        item.decrement(toTransfer);
                    }
                }

                if (!item.isEmpty()) {
                    for (int i = 0; i < inv.size(); ++i) {
                        if (inv.getStack(i).isEmpty()) {
                            inv.setStack(i, item.copy());
                            item.setCount(0);
                            break;
                        }
                    }
                }
            }
        }
    }

    private void playAnimation(ServerWorld world, BlockPos pos, boolean open) {
        BlockEntity be = world.getBlockEntity(pos);
        if (be instanceof ChestBlockEntity) {
            world.addSyncedBlockEvent(pos, be.getCachedState().getBlock(), 1, open ? 1 : 0);
            world.playSound(
                null,
                pos,
                open ? SoundEvents.BLOCK_CHEST_OPEN : SoundEvents.BLOCK_CHEST_CLOSE,
                SoundCategory.BLOCKS,
                0.5F,
                world.random.nextFloat() * 0.1F + 0.9F
            );
        } else if (be instanceof BarrelBlockEntity) {
            world.setBlockState(pos, be.getCachedState().with(BarrelBlock.OPEN, open), 3);
            world.playSound(
                null,
                pos,
                open ? SoundEvents.BLOCK_BARREL_OPEN : SoundEvents.BLOCK_BARREL_CLOSE,
                SoundCategory.BLOCKS,
                0.5F,
                world.random.nextFloat() * 0.1F + 0.9F
            );
        }
    }
}
