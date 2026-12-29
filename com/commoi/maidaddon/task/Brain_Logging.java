package com.commoi.maidaddon.task;

import com.commoi.maidaddon.config.MaidAddonConfig;
import com.github.tartaricacid.touhoulittlemaid.config.subconfig.MaidConfig;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.block.BlockState;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.brain.task.MultiTickTask;
import net.minecraft.item.AxeItem;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.Vec3i;
import net.minecraft.world.World;

public class Brain_Logging extends MultiTickTask<LivingEntity> {
    private State currentState;
    private BlockPos treeBasePos;
    private int scanCooldown;
    private float breakProgress;
    private int keepRunningTicks;
    private static final int VERTICAL_RADIUS = 6;
    private static final double MAX_REACH_SQ = 9.0;
    private static final int TASK_TIMEOUT = 3600;

    public Brain_Logging() {
        super(Map.of());
        this.currentState = State.SCANNING;
        this.treeBasePos = null;
        this.scanCooldown = 0;
        this.breakProgress = 0.0F;
        this.keepRunningTicks = 0;
    }

    @Override
    protected boolean shouldRun(ServerWorld world, LivingEntity entity) {
        if (!(entity instanceof EntityMaid maid)) {
            return false;
        } else {
            ItemStack stack = maid.getMainHandStack();
            if (!maid.isSitting()
                && stack.getItem() instanceof AxeItem
                && (MaidAddonConfig.LOGGING_ALLOW_TOOL_BREAK.get() || stack.getMaxDamage() - stack.getDamage() > 1)) {
                if (this.currentState == State.SCANNING && this.scanCooldown-- <= 0) {
                    this.findNearestTree(world, maid, MaidConfig.MAID_WORK_RANGE.get()).ifPresent(pos -> {
                        List<BlockPos> treeLogs = this.findConnectedLogs(world, pos);
                        if (!treeLogs.isEmpty()) {
                            this.treeBasePos = this.findLowestLog(treeLogs);
                            this.currentState = State.MOVING;
                            this.breakProgress = 0.0F;
                            this.keepRunningTicks = 0;
                        }
                    });
                    this.scanCooldown = 20;
                }

                return this.treeBasePos != null;
            } else {
                return false;
            }
        }
    }

    @Override
    protected void run(ServerWorld world, LivingEntity entity, long time) {
    }

    @Override
    protected void keepRunning(ServerWorld world, LivingEntity entity, long time) {
        if (entity instanceof EntityMaid maid) {
            ++this.keepRunningTicks;
            switch (this.currentState) {
                case MOVING:
                    if (this.treeBasePos == null || !this.isLog(world.getBlockState(this.treeBasePos))) {
                        this.finish(world, maid);
                        return;
                    }
//Oops...
                                       if (maid.squaredDistanceTo(Vec3d.ofCenter(this.treeBasePos)) > 9.0) {
                        maid.getNavigation().startMovingTo(this.treeBasePos.getX() + 0.5, this.treeBasePos.getY(), this.treeBasePos.getZ() + 0.5, 0.6);
                    } else {
                        maid.getNavigation().stop();
                        this.currentState = State.CHOPPING;
                    }
                    break;
                case CHOPPING:
                    if (this.treeBasePos == null || !this.isLog(world.getBlockState(this.treeBasePos))) {
                        this.finish(world, maid);
                        return;
                    }
                    maid.getNavigation().stop();
                    this.processBreaking(world, maid, this.treeBasePos);
                    break;
            }
        }
    }
//Yeah...
        @Override
    protected boolean shouldKeepRunning(ServerWorld world, LivingEntity entity, long time) {
                return this.treeBasePos != null && 3600 > this.keepRunningTicks;     }      @Override     protected void finishRunning(ServerWorld world, LivingEntity entity, long time) {         this.finish(world, entity);     }      protected void finish(ServerWorld world, LivingEntity entity) {         if (entity instanceof EntityMaid maid) {             this.resetNavigation(maid, world, false);         }     }      private void processBreaking(ServerWorld world, EntityMaid maid, BlockPos currentTarget) {         maid.getLookControl().lookAt(             currentTarget.getX() + 0.5,             currentTarget.getY() + 0.5,             currentTarget.getZ() + 0.5         );         maid.swingHand(Hand.MAIN_HAND);         float progressPerTick = this.calculateBreakDelta(maid, world, world.getBlockState(currentTarget));         List<BlockPos> treeLogs = this.findConnectedLogs(world, currentTarget);
//Three
        this.breakProgress += progressPerTick / (float) Math.max(1, treeLogs.size());
        world.setBlockBreakingInfo(maid.getId(), currentTarget, (int) (this.breakProgress * 10.0F));
        if (this.breakProgress >= 1.0F) {
            ItemStack axe = maid.getMainHandStack();
            var enchantmentRegistry = world.getRegistryManager().getOrThrow(RegistryKeys.ENCHANTMENT);
            int unbreakingLevel = EnchantmentHelper.getLevel(
                enchantmentRegistry.getOrThrow(Enchantments.UNBREAKING),
                axe
            );

            for (BlockPos logPos : treeLogs) {
                if (!MaidAddonConfig.LOGGING_ALLOW_TOOL_BREAK.get() && axe.getMaxDamage() - axe.getDamage() <= 1) {
                    break;
                }

                world.breakBlock(logPos, true, maid);
                if (world.random.nextInt(unbreakingLevel + 1) == 0) {
                    axe.damage(1, maid, EquipmentSlot.MAINHAND);
                }

                if (axe.isEmpty()) {
                    break;
                }
            }

            this.resetNavigation(maid, world, true);
        }
    }

    private float calculateBreakDelta(EntityMaid maid, World world, BlockState state) {
        float hardness = state.getHardness(world, maid.getBlockPos());
        if (hardness == -1.0F) {
            return 0.0F;
        } else {
            ItemStack stack = maid.getMainHandStack();
            float speed = stack.getMiningSpeedMultiplier(state);
            if (speed > 1.0F) {
                var enchantmentRegistry = world.getRegistryManager().getOrThrow(RegistryKeys.ENCHANTMENT);
                int efficiency = EnchantmentHelper.getLevel(
                    enchantmentRegistry.getOrThrow(Enchantments.EFFICIENCY),
                    stack
                );
                if (efficiency > 0) {
                    speed += (float) (efficiency * efficiency + 1);
                }
            }

            return speed / hardness / 30.0F;
        }
    }

    private void tryPlaceSapling(ServerWorld world, EntityMaid maid) {
        if (MaidAddonConfig.LOGGING_AUTO_REPLANT.get() && this.treeBasePos != null) {
            for (int i = 0; i < maid.getMaidInv().getSlots(); ++i) {
                ItemStack stack = maid.getMaidInv().getStackInSlot(i);
                Item item = stack.getItem();
                if (item instanceof BlockItem blockItem) {
                    BlockState saplingState = blockItem.getBlock().getDefaultState();
                    if (saplingState.isIn(BlockTags.SAPLINGS)
                        && world.getBlockState(this.treeBasePos).isAir()
                        && saplingState.canPlaceAt(world, this.treeBasePos)) {
                        world.setBlockState(this.treeBasePos, saplingState);
                        stack.decrement(1);
                        maid.swingHand(Hand.MAIN_HAND);
                        return;
                    }
                }
            }
        }
    }

    private boolean isLog(BlockState state) {
        Identifier id = Registries.BLOCK.getId(state.getBlock());
        return MaidAddonConfig.LOGGING_WHITELIST.get().contains(id.toString())
            || (state.isIn(BlockTags.LOGS) && !MaidAddonConfig.LOGGING_BLACKLIST.get().contains(id.toString()));
    }

    private boolean isValidLog(ServerWorld world, BlockPos pos, BlockState state) {
        if (!this.isLog(state)) {
            return false;
        } else if (MaidAddonConfig.LOGGING_CHOP_PLACED.get()) {
            return true;
        } else {
            return MaidAddonConfig.LOGGING_WHITELIST.get().contains(Registries.BLOCK.getId(state.getBlock()).toString())
                || this.hasConnectedLeaves(world, pos);
        }
    }

    private boolean hasConnectedLeaves(ServerWorld world, BlockPos logPos) {
        for (int y = 0; y <= 6; ++y) {
            for (int x = -2; x <= 2; ++x) {
                for (int z = -2; z <= 2; ++z) {
                    if (world.getBlockState(logPos.add(x, y, z)).isIn(BlockTags.LEAVES)) {
                        return true;
                    }
                }
            }
        }

        return false;
    }

    private List<BlockPos> findConnectedLogs(ServerWorld world, BlockPos startPos) {
        List<BlockPos> logs = new ArrayList<>();
//sorry about this straight part
List<BlockPos> checkList = new ArrayList<>();
checkList.add(startPos);
while (!checkList.isEmpty() && logs.size() < 50) {
BlockPos current = checkList.remove(0);
if (!logs.contains(current) && this.isLog(world.getBlockState(current))) {
logs.add(current);
for (Direction dir : Direction.values()) {
checkList.add(current.offset(dir));
}
}
}
return logs;
}
private BlockPos findLowestLog(List<BlockPos> logs) {
return logs.stream().min(Comparator.comparingInt(Vec3i::getY)).orElse(null);
}
private Optional<BlockPos> findNearestTree(ServerWorld world, EntityMaid maid, int range) {
BlockPos maidPos = maid.getBlockPos();
return BlockPos.findClosest(
maidPos,
range,
6,
pos -> this.isValidLog(world, pos, world.getBlockState(pos))
&& (world.getBlockState(pos.down()).isIn(BlockTags.DIRT) || this.isLog(world.getBlockState(pos.down())))
);
}
private void resetNavigation(EntityMaid maid, ServerWorld world, boolean planted) {
if (planted) {
this.tryPlaceSapling(world, maid);
}
if (this.treeBasePos != null) {
world.setBlockBreakingInfo(maid.getId(), this.treeBasePos, -1);
}
this.treeBasePos = null;
this.breakProgress = 0.0F;
this.keepRunningTicks = 0;
this.currentState = State.SCANNING;
maid.getNavigation().stop();
}
private enum State {
SCANNING,
MOVING,
CHOPPING
}
}
