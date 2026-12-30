package com.commoi.maidaddon.task;

import cn.sh1rocu.touhoulittlemaid.util.itemhandler.ItemStackHandler;
import com.commoi.maidaddon.config.MaidAddonConfig;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.brain.task.MultiTickTask;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.projectile.thrown.LingeringPotionEntity;
import net.minecraft.entity.projectile.thrown.PotionEntity;
import net.minecraft.entity.projectile.thrown.SplashPotionEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.LingeringPotionItem;
import net.minecraft.item.SplashPotionItem;
import net.minecraft.potion.Potion;
import net.minecraft.potion.Potions;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.EntityTypeTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Vec3d;

public class Brain_Alchemist extends MultiTickTask<LivingEntity> {
    private int cooldownTimer = 0;
    private int aimTicks = 0;
    private LivingEntity cachedTarget = null;
    private FindResult cachedResult = null;
    private static final double THROW_RANGE_SQ = 225.0;
    private static final int DARKNESS_THRESHOLD = 7;
    private static final double MIN_THROW_DIST_SQ = 9.0;
    private static final Set<RegistryEntry<Potion>> FIRE_POTIONS = new HashSet<>();
    private static final Set<RegistryEntry<Potion>> HEAL_POTIONS = new HashSet<>();
    private static final Set<RegistryEntry<Potion>> NIGHT_VISION_POTIONS = new HashSet<>();
    private static final Set<RegistryEntry<Potion>> SWIFTNESS_POTIONS = new HashSet<>();
    private static final Set<RegistryEntry<Potion>> LEAPING_POTIONS = new HashSet<>();
    private static final Set<RegistryEntry<Potion>> SLOW_FALLING_POTIONS = new HashSet<>();
    private static final Set<RegistryEntry<Potion>> WATER_BREATHING_POTIONS = new HashSet<>();
    private static final Set<RegistryEntry<Potion>> STRENGTH_POTIONS = new HashSet<>();
    private static final Set<RegistryEntry<Potion>> TURTLE_MASTER_POTIONS = new HashSet<>();
    private static final Set<RegistryEntry<Potion>> INVISIBILITY_POTIONS = new HashSet<>();
    private static final Set<RegistryEntry<Potion>> LUCK_POTIONS = new HashSet<>();
    private static final Set<RegistryEntry<Potion>> HARM_POTIONS = new HashSet<>();
    private static final Set<RegistryEntry<Potion>> POISON_POTIONS = new HashSet<>();
    private static final Set<RegistryEntry<Potion>> WEAKNESS_POTIONS = new HashSet<>();
    private static final Set<RegistryEntry<Potion>> SLOWNESS_POTIONS = new HashSet<>();
    private static final Set<RegistryEntry<Potion>> WITHER_POTIONS = new HashSet<>();

    public Brain_Alchemist() {
        super(ImmutableMap.of());
    }

    private float getHealThreshold() {
        return MaidAddonConfig.ALCHEMIST_HEAL_THRESHOLD.get().floatValue();
    }

    private List<LivingEntity> getTargets(EntityMaid maid, ServerWorld world) {
        List<LivingEntity> targets = new ArrayList<>();
        LivingEntity owner = maid.getOwner();
        if (owner != null && owner.isAlive() && 225.0 >= maid.squaredDistanceTo(owner)) {
            targets.add(owner);
        }

        if (MaidAddonConfig.ALCHEMIST_POTIONS_SELF.get()) {
            targets.add(maid);
        }

        if (MaidAddonConfig.ALCHEMIST_THROW_NEGATIVE.get()) {
            List<HostileEntity> enemies = world.getEntitiesByClass(
                HostileEntity.class,
                maid.getBoundingBox().expand(10.0),
                e -> e.isAlive() && !e.isTeammate(maid)
            );
            targets.addAll(enemies);
        }

        return targets;
    }

    @Override
    protected boolean shouldRun(ServerWorld world, LivingEntity entity) {
        if (entity instanceof EntityMaid maid) {
            if (maid.isSitting()) {
                return false;
            } else if (this.cooldownTimer > 0) {
                --this.cooldownTimer;
                return false;
            } else {
                List<LivingEntity> targets = this.getTargets(maid, world);
                if (targets.isEmpty()) {
                    return false;
                } else {
                    for (LivingEntity target : targets) {
                        FindResult res = this.determinePotionForTarget(world, maid, target);
                        if (res != null && res.found) {
                            this.cachedTarget = target;
                            this.cachedResult = res;
                            this.aimTicks = 0;
                            return true;
                        }
                    }

                    this.cooldownTimer = 20;
                    return false;
                }
            }
        } else {
            return false;
        }
    }

    @Override
    protected boolean shouldKeepRunning(ServerWorld world, LivingEntity entity, long time) {
        return this.cachedTarget != null && this.cachedTarget.isAlive() && this.cachedResult != null;
    }

    @Override
    protected void run(ServerWorld world, LivingEntity entity, long time) {
    }

    @Override
    protected void keepRunning(ServerWorld world, LivingEntity entity, long time) {
        if (entity instanceof EntityMaid maid) {
            if (this.cachedTarget != null && this.cachedResult != null) {
                if (this.cachedTarget instanceof HostileEntity) {
                    LivingEntity owner = maid.getOwner();
                    double friendlyFireRange = MaidAddonConfig.ALCHEMIST_FRIENDLY_FIRE_RANGE.get();
                    if (owner != null && friendlyFireRange * friendlyFireRange > owner.squaredDistanceTo(this.cachedTarget)) {
                        this.finishRunning(world, maid, time);
                        return;
                    }

                    if (9.0 > maid.squaredDistanceTo(this.cachedTarget)) {
                        Vec3d awayVec = maid.getPos().subtract(this.cachedTarget.getPos()).normalize().multiply(3.0);
                        maid.getNavigation().startMovingTo(maid.getX() + awayVec.x, maid.getY(), maid.getZ() + awayVec.z, 1.2);
                        return;
                    }
                }

                maid.getLookControl().lookAt(this.cachedTarget, 30.0F, 30.0F);
                int delayConfig = MaidAddonConfig.ALCHEMIST_THROW_DELAY.get();
                if (delayConfig > this.aimTicks) {
                    ++this.aimTicks;
                } else {
                    if (!this.cachedResult.isMainHand) {
                        this.swapToMainHand(maid, this.cachedResult);
                    }

                    ItemStack handStack = maid.getMainHandStack();
                    if (!handStack.isEmpty()) {
                        this.performThrow(world, maid, this.cachedTarget, handStack);
                        if (!MaidAddonConfig.ALCHEMIST_INFINITE_POTIONS.get()) {
                            handStack.decrement(1);
                        }
                    }

                    this.cooldownTimer = MaidAddonConfig.ALCHEMIST_THROW_COOLDOWN.get();
                    this.cachedTarget = null;
                    this.cachedResult = null;
                    this.aimTicks = 0;
                }
            }
        }
    }

    @Override
    protected void finishRunning(ServerWorld world, LivingEntity entity, long time) {
        this.cachedTarget = null;
        this.cachedResult = null;
        this.aimTicks = 0;
    }

    private void swapToMainHand(EntityMaid maid, FindResult result) {
        ItemStack currentMain = maid.getMainHandStack();
        ItemStack potionItem = result.stack;
        if (result.isOffHand) {
            maid.equipStack(EquipmentSlot.MAINHAND, potionItem);
            maid.equipStack(EquipmentSlot.OFFHAND, currentMain);
        } else if (result.slot != -1) {
            maid.equipStack(EquipmentSlot.MAINHAND, potionItem);
            maid.getMaidInv().setStackInSlot(result.slot, currentMain);
        }
    }

    private FindResult determinePotionForTarget(ServerWorld world, EntityMaid maid, LivingEntity target) {
        boolean isEnemy = target instanceof HostileEntity;
        return isEnemy ? this.determineEnemyPotions(maid, target) : this.determineFriendlyPotions(world, maid, target);
    }

    private FindResult determineFriendlyPotions(ServerWorld world, EntityMaid maid, LivingEntity target) {
        if (!MaidAddonConfig.ALCHEMIST_THROW_POSITIVE.get()) {
            return null;
        } else {
            if (target.getMaxHealth() * this.getHealThreshold() > target.getHealth()) {
                FindResult res = this.findPotion(maid, HEAL_POTIONS);
                if (res.found) {
                    return res;
                }
            }

            if (target.isOnFire() && !target.hasStatusEffect(StatusEffects.FIRE_RESISTANCE)) {
                FindResult res = this.findPotion(maid, FIRE_POTIONS);
                if (res.found) {
                    return res;
                }
            }

            boolean inCombat = target.getAttacker() != null || target.getAttacking() != null;
            if (inCombat) {
                if (!target.hasStatusEffect(StatusEffects.RESISTANCE)) {
                    FindResult res = this.findPotion(maid, TURTLE_MASTER_POTIONS);
                    if (res.found) {
                        return res;
                    }

                   //SOrry
                   //_________________________________________________________________________________________________________________________________
}
if (!target.hasStatusEffect(StatusEffects.STRENGTH)) {
FindResult res = this.findPotion(maid, STRENGTH_POTIONS);
if (res.found) {
return res;
}
}
}
if (target.fallDistance > 3.0F && !target.hasStatusEffect(StatusEffects.SLOW_FALLING)) {
FindResult res = this.findPotion(maid, SLOW_FALLING_POTIONS);
if (res.found) {
return res;
}
}
if (target.isSubmergedIn(FluidTags.WATER) && !target.hasStatusEffect(StatusEffects.WATER_BREATHING)) {
FindResult res = this.findPotion(maid, WATER_BREATHING_POTIONS);
if (res.found) {
return res;
}
}
if (7 > world.getLightLevel(target.getBlockPos()) && !target.hasStatusEffect(StatusEffects.NIGHT_VISION)) {
FindResult res = this.findPotion(maid, NIGHT_VISION_POTIONS);
if (res.found) {
return res;
}
}
if (!target.hasStatusEffect(StatusEffects.SPEED)) {
FindResult res = this.findPotion(maid, SWIFTNESS_POTIONS);
if (res.found) {
return res;
}
}
return null;
}
}
private FindResult determineEnemyPotions(EntityMaid maid, LivingEntity target) {
if (!MaidAddonConfig.ALCHEMIST_THROW_NEGATIVE.get()) {
return null;
} else {
boolean isUndead = target.getType().isIn(EntityTypeTags.UNDEAD);
boolean isArthropod = target.getType().isIn(EntityTypeTags.ARTHROPOD);
if (isUndead) {
if (MaidAddonConfig.ALCHEMIST_HEAL_UNDEAD.get()) {
FindResult res = this.findPotion(maid, HEAL_POTIONS);
if (res.found) {
return res;
}
}
} else if (isArthropod) {
FindResult harmRes = this.findPotion(maid, HARM_POTIONS);
if (harmRes.found) {
return harmRes;
}
} else {
FindResult defaultHarmRes = this.findPotion(maid, HARM_POTIONS);
if (defaultHarmRes.found) {
return defaultHarmRes;
}
if (!target.hasStatusEffect(StatusEffects.POISON)) {
FindResult res = this.findPotion(maid, POISON_POTIONS);
if (res.found) {
return res;
}
}
}
if (!isUndead && !target.hasStatusEffect(StatusEffects.WITHER)) {
FindResult res = this.findPotion(maid, WITHER_POTIONS);
if (res.found) {
return res;
}
}
if (!target.hasStatusEffect(StatusEffects.WEAKNESS)) {
FindResult res = this.findPotion(maid, WEAKNESS_POTIONS);
if (res.found) {
return res;
}
}
if (!target.hasStatusEffect(StatusEffects.SLOWNESS)) {
FindResult res = this.findPotion(maid, SLOWNESS_POTIONS);
if (res.found) {
return res;
}
}
return null;
}
}
private void performThrow(ServerWorld world, EntityMaid maid, LivingEntity target, ItemStack stack) {
Vec3d spawnPos = maid.getEyePos().add(maid.getRotationVector().multiply(0.3));
PotionEntity potionEntity = stack.getItem() instanceof LingeringPotionItem
? new LingeringPotionEntity(world, maid, stack)
: new SplashPotionEntity(world, maid, stack);
potionEntity.setPosition(spawnPos.x, spawnPos.y, spawnPos.z);
double dx = target.getX() - maid.getX();
double dy = target.getBodyY(0.33) - spawnPos.y;
double dz = target.getZ() - maid.getZ();
double dist = Math.sqrt(dx * dx + dz * dz);
float velocity = 0.75F;
double arcFactor = dist * 0.15;
potionEntity.setVelocity(dx, dy + arcFactor, dz, velocity, 4.0F);
world.spawnEntity(potionEntity);
world.playSound(
null,
maid.getX(),
maid.getY(),
maid.getZ(),
SoundEvents.ENTITY_SPLASH_POTION_THROW,
SoundCategory.NEUTRAL,
0.5F,
0.4F / (world.getRandom().nextFloat() * 0.4F + 0.8F)
);
maid.swingHand(Hand.MAIN_HAND);
}
private FindResult findPotion(EntityMaid maid, Set<RegistryEntry<Potion>> validPotions) {
if (this.isValidStack(maid.getMainHandStack(), validPotions)) {
return new FindResult(true, maid.getMainHandStack(), -1, true, false);
} else if (this.isValidStack(maid.getOffHandStack(), validPotions)) {
return new FindResult(true, maid.getOffHandStack(), -1, false, true);
} else {
if (MaidAddonConfig.ALCHEMIST_USE_BACKPACK.get()) {
ItemStackHandler inv = maid.getMaidInv();
for (int i = 0; i < inv.getSlots(); ++i) {
ItemStack stack = inv.getStackInSlot(i);
if (this.isValidStack(stack, validPotions)) {
return new FindResult(true, stack, i, false, false);
}
}
}
return new FindResult(false, ItemStack.EMPTY, -1, false, false);
}
}
private boolean isValidStack(ItemStack stack, Set<RegistryEntry<Potion>> validPotions) {
if (stack.isEmpty()) {
return false;
} else if (!(stack.getItem() instanceof SplashPotionItem) && !(stack.getItem() instanceof LingeringPotionItem)) {
return false;
} else {
PotionContentsComponent contents = stack.getOrDefault(DataComponentTypes.POTION_CONTENTS, PotionContentsComponent.DEFAULT);
return contents.potion().map(validPotions::contains).orElse(false);
}
}
static {
FIRE_POTIONS.add(Potions.FIRE_RESISTANCE);
FIRE_POTIONS.add(Potions.LONG_FIRE_RESISTANCE);
HEAL_POTIONS.add(Potions.HEALING);
HEAL_POTIONS.add(Potions.STRONG_HEALING);
HEAL_POTIONS.add(Potions.REGENERATION);
HEAL_POTIONS.add(Potions.LONG_REGENERATION);
HEAL_POTIONS.add(Potions.STRONG_REGENERATION);
SLOW_FALLING_POTIONS.add(Potions.SLOW_FALLING);
SLOW_FALLING_POTIONS.add(Potions.LONG_SLOW_FALLING);
WATER_BREATHING_POTIONS.add(Potions.WATER_BREATHING);
WATER_BREATHING_POTIONS.add(Potions.LONG_WATER_BREATHING);
STRENGTH_POTIONS.add(Potions.STRENGTH);
STRENGTH_POTIONS.add(Potions.LONG_STRENGTH);
STRENGTH_POTIONS.add(Potions.STRONG_STRENGTH);
TURTLE_MASTER_POTIONS.add(Potions.TURTLE_MASTER);
TURTLE_MASTER_POTIONS.add(Potions.LONG_TURTLE_MASTER);
TURTLE_MASTER_POTIONS.add(Potions.STRONG_TURTLE_MASTER);
NIGHT_VISION_POTIONS.add(Potions.NIGHT_VISION);
NIGHT_VISION_POTIONS.add(Potions.LONG_NIGHT_VISION);
SWIFTNESS_POTIONS.add(Potions.SWIFTNESS);
SWIFTNESS_POTIONS.add(Potions.LONG_SWIFTNESS);
SWIFTNESS_POTIONS.add(Potions.STRONG_SWIFTNESS);
LEAPING_POTIONS.add(Potions.LEAPING);
LEAPING_POTIONS.add(Potions.LONG_LEAPING);
LEAPING_POTIONS.add(Potions.STRONG_LEAPING);
INVISIBILITY_POTIONS.add(Potions.INVISIBILITY);
INVISIBILITY_POTIONS.add(Potions.LONG_INVISIBILITY);
LUCK_POTIONS.add(Potions.LUCK);
HARM_POTIONS.add(Potions.HARMING);
HARM_POTIONS.add(Potions.STRONG_HARMING);
POISON_POTIONS.add(Potions.POISON);
POISON_POTIONS.add(Potions.LONG_POISON);
POISON_POTIONS.add(Potions.STRONG_POISON);
WEAKNESS_POTIONS.add(Potions.WEAKNESS);
WEAKNESS_POTIONS.add(Potions.LONG_WEAKNESS);
SLOWNESS_POTIONS.add(Potions.SLOWNESS);
SLOWNESS_POTIONS.add(Potions.LONG_SLOWNESS);
SLOWNESS_POTIONS.add(Potions.STRONG_SLOWNESS);
}
private static class FindResult {
boolean found;
ItemStack stack;
int slot;
boolean isMainHand;
boolean isOffHand;
public FindResult(boolean found, ItemStack stack, int slot, boolean isMainHand, boolean isOffHand) {
this.found = found;
this.stack = stack;
this.slot = slot;
this.isMainHand = isMainHand;
this.isOffHand = isOffHand;
}
}
}
