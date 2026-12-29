package com.commoi.maidaddon.task;

import com.commoi.maidaddon.config.MaidAddonConfig;
import com.commoi.maidaddon.task.fuel.FuelingAlgorithm;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.block.AbstractFurnaceBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.ai.brain.task.MultiTickTask;
import net.minecraft.item.ItemStack;
import net.minecraft.recipe.RecipeEntry;
import net.minecraft.recipe.RecipeType;
import net.minecraft.recipe.SmeltingRecipe;
import net.minecraft.recipe.input.SingleStackRecipeInput;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;

public class Brain_Fueling extends MultiTickTask<EntityMaid> {
    private static final Map<BlockPos, Long> fueledFurnaces = new HashMap<>();
    private BlockPos targetFurnace = null;
    private int taskCooldown = 0;
    private ItemStack bestFuel;

    public Brain_Fueling() {
        super(Map.of());
        this.bestFuel = ItemStack.EMPTY;
    }

    @Override
    protected boolean shouldRun(ServerWorld world, EntityMaid maid) {
        if (!maid.isSitting() && this.hasFuel(world, maid)) {
            fueledFurnaces.entrySet().removeIf(entry -> entry.getValue() < world.getTime());
            this.targetFurnace = this.findNearbyFurnace(world, maid);
            return this.targetFurnace != null;
        } else {
            return false;
        }
    }

    @Override
    protected void run(ServerWorld world, EntityMaid maid, long time) {
        this.taskCooldown = 60;
        this.bestFuel = ItemStack.EMPTY;
    }

    @Override
    protected void keepRunning(ServerWorld world, EntityMaid maid, long time) {
        if (this.targetFurnace == null) {
            this.taskCooldown = 0;
        } else {
            --this.taskCooldown;
            maid.getLookControl().lookAt(
                this.targetFurnace.getX(),
                this.targetFurnace.getY(),
                this.targetFurnace.getZ()
            );
            if (maid.squaredDistanceTo(this.targetFurnace.toCenterPos()) > 6.0) {
                maid.getNavigation().startMovingTo(
                    this.targetFurnace.getX(),
                    this.targetFurnace.getY(),
                    this.targetFurnace.getZ(),
                    0.7
                );
            } else {
                maid.getNavigation().stop();
                if (this.taskCooldown <= 40 && this.bestFuel.isEmpty()) {
                    BlockEntity be = world.getBlockEntity(this.targetFurnace);
                    if (be instanceof AbstractFurnaceBlockEntity furnace) {
                        this.findBestFuel(world, maid, furnace).ifPresent(fuel -> this.bestFuel = fuel);
                    }
                }

                if (!this.bestFuel.isEmpty() && this.taskCooldown <= 20) {
                    if (maid.getMainHandStack().getItem() != this.bestFuel.getItem()) {
                        for (int i = 0; i < maid.getMaidInv().getSlots(); ++i) {
                            if (maid.getMaidInv().getStackInSlot(i).getItem() == this.bestFuel.getItem()) {
                                ItemStack currentMainHand = maid.getMainHandStack().copy();
                                maid.setStackInHand(Hand.MAIN_HAND, maid.getMaidInv().getStackInSlot(i));
                                maid.getMaidInv().setStackInSlot(i, currentMainHand);
                                break;
                            }
                        }
                    }

                    BlockEntity be = world.getBlockEntity(this.targetFurnace);
                    if (be instanceof AbstractFurnaceBlockEntity furnace) {
                        ItemStack fuelToInsert = maid.getMainHandStack().split(this.bestFuel.getCount());
                        furnace.setStack(1, fuelToInsert);
                    }

                    this.taskCooldown = 0;
                }
            }
        }
    }

    @Override
    protected boolean shouldKeepRunning(ServerWorld world, EntityMaid maid, long time) {
        if (this.targetFurnace != null && this.taskCooldown > 0) {
            return true;
        } else {
            if (this.targetFurnace != null) {
                fueledFurnaces.put(
                    this.targetFurnace,
                    world.getTime() + (long) MaidAddonConfig.FUELING_FURNACE_COOLDOWN.get()
                );
            }

            return false;
        }
    }

    private BlockPos findNearbyFurnace(ServerWorld world, EntityMaid maid) {
        int range = 8;
        BlockPos maidPos = maid.getBlockPos();
        long currentTime = world.getTime();
        List<? extends String> itemBlacklist = MaidAddonConfig.FUELING_ITEM_BLACKLIST.get();

        for (BlockPos pos : BlockPos.iterate(maidPos.add(-range, -range, -range), maidPos.add(range, range, range))) {
            if (currentTime >= fueledFurnaces.getOrDefault(pos, 0L)) {
                BlockEntity be = world.getBlockEntity(pos);
                if (be instanceof AbstractFurnaceBlockEntity furnace) {
                    ItemStack input = furnace.getStack(0);
                    String itemId = Registries.ITEM.getId(input.getItem()).toString();
                    if (!input.isEmpty() && !itemBlacklist.contains(itemId)) {
                        BlockState state = world.getBlockState(pos);
                        if (furnace.getStack(1).isEmpty() && !state.get(AbstractFurnaceBlock.LIT)) {
                            return pos.toImmutable();
                        }
                    }
                }
            }
        }

        return null;
    }

    private Optional<ItemStack> findBestFuel(ServerWorld world, EntityMaid maid, AbstractFurnaceBlockEntity furnace) {
        List<ItemStack> fuels = new ArrayList<>();
        if (this.isFuel(world, maid.getMainHandStack())) {
            fuels.add(maid.getMainHandStack());
        }

        if (MaidAddonConfig.FUELING_USE_INVENTORY_FUELS.get()) {
            List<? extends String> blacklist = MaidAddonConfig.FUELING_BLACKLIST.get();

            for (int i = 0; i < maid.getMaidInv().getSlots(); ++i) {
                ItemStack stack = maid.getMaidInv().getStackInSlot(i);
                String itemId = Registries.ITEM.getId(stack.getItem()).toString();
                if (this.isFuel(world, stack) && !blacklist.contains(itemId)) {
                    fuels.add(stack);
                }
            }
        }

        if (fuels.isEmpty()) {
            return Optional.empty();
        } else {
            FuelingAlgorithm algorithm = MaidAddonConfig.FUELING_ALGORITHM.get();
            Optional<RecipeEntry<SmeltingRecipe>> recipe = world.getRecipeManager()
                .getFirstMatch(RecipeType.SMELTING, new SingleStackRecipeInput(furnace.getStack(0)), world);
            int itemsToSmelt = furnace.getStack(0).getCount();

            switch (algorithm) {
                case BEST_FUEL:
                    return fuels.stream().max(Comparator.comparingInt(stack -> this.getFuelTime(world, stack)));
                case WORST_FUEL:
                    return fuels.stream().min(Comparator.comparingInt(stack -> this.getFuelTime(world, stack)));
                case COST_EFFICIENCY:
                    if (recipe.isEmpty()) {
                        return Optional.empty();
                    }

                    int cookTimePerItem = recipe.get().value().getCookingTime();
                    int requiredBurnTime = cookTimePerItem * itemsToSmelt;
                    return fuels.stream()
                        .min(Comparator.comparingInt(fuel -> {
                            int fuelTime = this.getFuelTime(world, fuel);
                            if (fuelTime == 0) {
                                return Integer.MAX_VALUE;
                            } else {
                                int needed = (int) Math.ceil((double) requiredBurnTime / (double) fuelTime);
                                int waste = needed * fuelTime - requiredBurnTime;
                                return MaidAddonConfig.FUELING_STRICTLY_NO_WASTE.get() && waste != 0
                                    ? Integer.MAX_VALUE
                                    : waste;
                            }
                        }))
                        .map(fuel -> {
                            int fuelTime = this.getFuelTime(world, fuel);
                            if (fuelTime == 0) {
                                return ItemStack.EMPTY;
                            } else {
                                int needed = (int) Math.ceil((double) requiredBurnTime / (double) fuelTime);
                                ItemStack result = fuel.copy();
                                result.setCount(needed);
                                return result;
                            }
                        });
                default:
                    return Optional.empty();
            }
        }
    }

    private boolean hasFuel(ServerWorld world, EntityMaid maid) {
        if (this.isFuel(world, maid.getMainHandStack())) {
            return true;
        } else {
            if (MaidAddonConfig.FUELING_USE_INVENTORY_FUELS.get()) {
                for (int i = 0; i < maid.getMaidInv().getSlots(); ++i) {
                    if (this.isFuel(world, maid.getMaidInv().getStackInSlot(i))) {
                        return true;
                    }
                }
            }

            return false;
        }
    }

    private boolean isFuel(ServerWorld world, ItemStack stack) {
        return this.getFuelTime(world, stack) > 0;
    }

    private int getFuelTime(ServerWorld world, ItemStack stack) {
        return world.getFuelRegistry().getFuelTicks(stack);
     }
}
