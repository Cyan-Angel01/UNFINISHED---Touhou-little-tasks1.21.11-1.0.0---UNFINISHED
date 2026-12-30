package com.commoi.maidaddon.task;

import com.commoi.maidaddon.config.MaidAddonConfig;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.brain.task.MultiTickTask;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;

public class Brain_Mining extends MultiTickTask<LivingEntity> {
    private BlockPos targetOre = null;
    private BlockPos lastTarget = null;
    private BlockPos currentObstruction = null;
    private int scanCooldown = 0;
    private float breakProgress = 0.0F;
    private boolean swingToggle = false;
    private int veinSize = 1;
    private static final double MAX_REACH_SQ = 16.0;

    public Brain_Mining() {
        super(Map.of());
    }

    @Override
    protected boolean shouldRun(ServerWorld world, LivingEntity entity) {
        if (entity instanceof EntityMaid maid) {
            ItemStack stack = maid.getMainHandStack();
            if (!maid.isSitting() && stack.isIn(ItemTags.PICKAXES)) {
                if (!MaidAddonConfig.MINING_ALLOW_TOOL_BREAK.get() && stack.getMaxDamage() - stack.getDamage() <= 1) {
                    return false;
                } else if (this.targetOre != null) {
                    return true;
                } else if (this.scanCooldown-- > 0) {
                    return false;
                } else {
                    this.scanCooldown = 20;
                    int range = MaidAddonConfig.MINING_SCAN_RANGE.get();
                    this.findNearestOre(world, maid, range).ifPresent(pos -> this.targetOre = pos);
                    return this.targetOre != null;
                }
            }
        }
        return false;
    }

    @Override
    protected void run(ServerWorld world, LivingEntity entity, long time) {
        if (this.targetOre != null && !this.targetOre.equals(this.lastTarget)) {
            this.veinSize = this.countVein(world, this.targetOre);
            this.breakProgress = 0.0F;
            this.currentObstruction = null;
            this.scanCooldown = 0;
            this.lastTarget = this.targetOre;
        }
    }

    @Override
    protected void keepRunning(ServerWorld world, LivingEntity entity, long time) {
        if (entity instanceof EntityMaid maid) {
            if (this.targetOre == null) {
                this.finishRunning(world, maid, time);
            } else {
                int mineRange = MaidAddonConfig.MINING_SCAN_RANGE.get();
                double searchRangeSq = (double) (mineRange * mineRange);
                if (maid.squaredDistanceTo(Vec3d.ofCenter(this.targetOre)) > searchRangeSq + 64.0) {
                    this.targetOre = null;
                } else if (world.getBlockState(this.targetOre).isAir()) {
                    this.targetOre = null;
                } else {
                    this.currentObstruction = this.findObstruction(world, maid, this.targetOre);
                    if (this.currentObstruction != null) {
                        this.processBreaking(world, maid, this.currentObstruction, false);
                    } else {
                        this.processBreaking(world, maid, this.targetOre, true);
                    }
                }
            }
        }
    }

    @Override
    protected boolean shouldKeepRunning(ServerWorld world, LivingEntity entity, long time) {
        if (!(entity instanceof EntityMaid maid)) {
            return false;
        }
        return (this.shouldRun(world, entity) || this.targetOre != null) && !maid.isSitting();
    }

    @Override
    protected void finishRunning(ServerWorld world, LivingEntity entity, long time) {
        if (entity instanceof EntityMaid maid) {
            this.resetNavigation(maid, world);
        }
    }

    private void processBreaking(ServerWorld world, EntityMaid maid, BlockPos pos, boolean isVein) {
        ItemStack stack = maid.getMainHandStack();
        if (!MaidAddonConfig.MINING_ALLOW_TOOL_BREAK.get() && stack.getMaxDamage() - stack.getDamage() <= 1) {
            this.finishRunning(world, maid, 0L);
        } else if (maid.squaredDistanceTo(Vec3d.ofCenter(pos)) > MAX_REACH_SQ) {
            maid.getNavigation().startMovingTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0.6);
        } else {
            maid.getNavigation().stop();
            maid.getLookControl().lookAt(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
            if (!maid.handSwinging && !this.swingToggle) {
                maid.swingHand(Hand.MAIN_HAND);
                this.swingToggle = true;
            } else if (!maid.handSwinging) {
                this.swingToggle = false;
            }

            float breakDelta = this.calculateBreakDelta(maid, world, world.getBlockState(pos));
            this.breakProgress += breakDelta / (isVein ? (float) Math.max(1, this.veinSize) : 1.0F);
            world.setBlockBreakingInfo(maid.getId(), pos, (int) (this.breakProgress * 10.0F));
            if (this.breakProgress >= 1.0F) {
                this.breakProgress = 0.0F;
                if (isVein) {
                    this.breakVein(world, maid, pos);
                    this.resetNavigation(maid, world);
                } else {
                    world.breakBlock(pos, true, maid);
                    stack.damage(1, maid, EquipmentSlot.MAINHAND);
                    if (this.currentObstruction != null) {
                        world.setBlockBreakingInfo(maid.getId(), this.currentObstruction, -1);
                        this.currentObstruction = null;
                    }
                }
            }
        }
    }

    private void breakVein(ServerWorld world, EntityMaid maid, BlockPos startPos) {
        List<BlockPos> toBreak = this.scanVein(world, startPos);
        ItemStack tool = maid.getMainHandStack();
        RegistryEntry<Enchantment> unbreakingEntry = world.getRegistryManager()
                .getOrThrow(RegistryKeys.ENCHANTMENT)
                .getOrThrow(Enchantments.UNBREAKING);
        int unbreaking = EnchantmentHelper.getLevel(unbreakingEntry, tool);

        for (BlockPos pos : toBreak) {
            if ((!MaidAddonConfig.MINING_ALLOW_TOOL_BREAK.get() && tool.getMaxDamage() - tool.getDamage() <= 1) || tool.isEmpty()) {
                break;
            }

            BlockState state = world.getBlockState(pos);

            for (ItemStack drop : Block.getDroppedStacks(state, world, pos, null, maid, tool)) {
                ItemEntity itemEntity = new ItemEntity(world, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, drop);
                itemEntity.setToDefaultPickupDelay();
                world.spawnEntity(itemEntity);
            }

            world.setBlockState(pos, Blocks.AIR.getDefaultState(), 3);
            world.playSound(null, pos, state.getSoundGroup().getBreakSound(), SoundCategory.BLOCKS, 1.0F, 1.0F);
            if (world.getRandom().nextInt(unbreaking + 1) == 0) {
                tool.damage(1, maid, EquipmentSlot.MAINHAND);
            }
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
                RegistryEntry<Enchantment> efficiencyEntry = world.getRegistryManager()
                        .getOrThrow(RegistryKeys.ENCHANTMENT)
                        .getOrThrow(Enchantments.EFFICIENCY);
                int efficiency = EnchantmentHelper.getLevel(efficiencyEntry, stack);
                if (efficiency > 0) {
                    speed += (float) (efficiency * efficiency + 1);
                }
            }

            if (maid.hasStatusEffect(StatusEffects.HASTE)) {
                speed *= 1.0F + (float) (maid.getStatusEffect(StatusEffects.HASTE).getAmplifier() + 1) * 0.2F;
            }

            return speed / hardness / (stack.isSuitableFor(state) ? 30.0F : 100.0F);
        }
    }

    private BlockPos findObstruction(ServerWorld world, EntityMaid maid, BlockPos target) {
        BlockHitResult result = world.raycast(new RaycastContext(
                maid.getEyePos(),
                Vec3d.ofCenter(target),
                RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE,
                maid
        ));
        return result.getType() == HitResult.Type.BLOCK && !result.getBlockPos().equals(target)
                ? result.getBlockPos()
                : null;
    }

    private void resetNavigation(EntityMaid maid, ServerWorld world) {

       //SORRYYYYYY

       if (this.targetOre != null) {
world.setBlockBreakingInfo(maid.getId(), this.targetOre, -1);
}
if (this.currentObstruction != null) {
world.setBlockBreakingInfo(maid.getId(), this.currentObstruction, -1);
}
this.targetOre = null;
this.currentObstruction = null;
this.breakProgress = 0.0F;
this.swingToggle = false;
this.veinSize = 1;
this.lastTarget = null;
maid.getNavigation().stop();
}
private int countVein(ServerWorld world, BlockPos startPos) {
return this.scanVein(world, startPos).size();
}
private List<BlockPos> scanVein(ServerWorld world, BlockPos startPos) {
BlockState startState = world.getBlockState(startPos);
Queue<BlockPos> queue = new LinkedList<>();
Set<BlockPos> visited = new HashSet<>();
List<BlockPos> result = new ArrayList<>();
queue.add(startPos);
visited.add(startPos);
int limit = MaidAddonConfig.MINING_MAX_VEIN_SIZE.get();
while (!queue.isEmpty() && result.size() < limit) {
BlockPos current = queue.poll();
result.add(current);
for (int x = -1; x <= 1; ++x) {
for (int y = -1; y <= 1; ++y) {
for (int z = -1; z <= 1; ++z) {
if (x != 0 || y != 0 || z != 0) {
BlockPos neighbor = current.add(x, y, z);
if (!visited.contains(neighbor) && this.isSameOreType(world.getBlockState(neighbor), startState)) {
visited.add(neighbor);
queue.add(neighbor);
}
}
}
}
}
}
return result;
}
private Optional<BlockPos> findNearestOre(ServerWorld world, EntityMaid maid, int range) {
BlockPos center = maid.getBlockPos();
List<BlockPos> potentialOres = new ArrayList<>();
for (BlockPos pos : BlockPos.iterate(center.add(-range, -range, -range), center.add(range, range, range))) {
if (this.isOre(world.getBlockState(pos))) {
potentialOres.add(pos.toImmutable());
}
}
return potentialOres.stream()
.filter(pos -> {
if (MaidAddonConfig.MINING_XRAY_MODE.get()) {
return true;
}
BlockHitResult result = world.raycast(new RaycastContext(
maid.getEyePos(),
Vec3d.ofCenter(pos),
RaycastContext.ShapeType.COLLIDER,
RaycastContext.FluidHandling.NONE,
maid
));
return result.getType() == HitResult.Type.BLOCK && result.getBlockPos().equals(pos);
})
.filter(pos -> !MaidAddonConfig.MINING_CHECK_TOOL_TIER.get() || maid.getMainHandStack().isSuitableFor(world.getBlockState(pos)))
.min(Comparator.comparingDouble(pos -> pos.getSquaredDistance(center)));
}
private boolean isOre(BlockState state) {
Identifier id = Registries.BLOCK.getId(state.getBlock());
if (MaidAddonConfig.MINING_WHITELIST.get().contains(id.toString())) {
return true;
} else if (MaidAddonConfig.MINING_BLACKLIST.get().contains(id.toString())) {
return false;
} else if (!state.isIn(BlockTags.LOGS) && !state.isIn(BlockTags.LEAVES) && !state.isIn(BlockTags.PLANKS)) {
return state.isIn(BlockTags.COAL_ORES)
|| state.isIn(BlockTags.IRON_ORES)
|| state.isIn(BlockTags.GOLD_ORES)
|| state.isIn(BlockTags.DIAMOND_ORES)
|| state.isIn(BlockTags.EMERALD_ORES)
|| state.isIn(BlockTags.LAPIS_ORES)
|| state.isIn(BlockTags.REDSTONE_ORES)
|| state.isIn(BlockTags.COPPER_ORES);
} else {
return false;
}
}
private boolean isSameOreType(BlockState state1, BlockState state2) {
if (state1.isIn(BlockTags.COAL_ORES) && state2.isIn(BlockTags.COAL_ORES)) {
return true;
} else if (state1.isIn(BlockTags.IRON_ORES) && state2.isIn(BlockTags.IRON_ORES)) {
return true;
} else if (state1.isIn(BlockTags.GOLD_ORES) && state2.isIn(BlockTags.GOLD_ORES)) {
return true;
} else if (state1.isIn(BlockTags.DIAMOND_ORES) && state2.isIn(BlockTags.DIAMOND_ORES)) {
return true;
} else if (state1.isIn(BlockTags.EMERALD_ORES) && state2.isIn(BlockTags.EMERALD_ORES)) {
return true;
} else if (state1.isIn(BlockTags.LAPIS_ORES) && state2.isIn(BlockTags.LAPIS_ORES)) {
return true;
} else if (state1.isIn(BlockTags.REDSTONE_ORES) && state2.isIn(BlockTags.REDSTONE_ORES)) {
return true;
} else if (state1.isIn(BlockTags.COPPER_ORES) && state2.isIn(BlockTags.COPPER_ORES)) {
return true;
} else {
return state1.getBlock() == state2.getBlock();
}
}
}
