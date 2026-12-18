package net.zombiegolem;
import java.util.Comparator;
import java.util.EnumSet;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.ZombieEntity;
import net.minecraft.entity.passive.IronGolemEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.ItemStackParticleEffect;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/**
 * Rage mode (red + fast + strong). Zombie beats the golem, rips BOTH arms off and hurls them away,
 * rips off the head and eats it, then lifts the headless body over his head, spins it and slams it into the ground.
 */
public class DismantleGolemGoal extends Goal {
    private final ZombieEntity zombie;
    private IronGolemEntity golem;
    private GolemPartEntity armR, armL, headP;
    private boolean arrived;
    private int timer, bites;
    private double ox, oy, oz; // golem's original position
    private long nextAllowed;

    public DismantleGolemGoal(ZombieEntity zombie) {
        this.zombie = zombie;
        setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }

    private ServerWorld world() { return (ServerWorld) zombie.getWorld(); }

    @Override public boolean canStart() {
        if (zombie.getWorld().isClient || zombie.getWorld().getTime() < nextAllowed) return false;
        golem = world().getEntitiesByClass(IronGolemEntity.class, zombie.getBoundingBox().expand(12),
                g -> g.isAlive() && g.getEquippedStack(EquipmentSlot.HEAD).isEmpty()).stream()
                .min(Comparator.comparingDouble(zombie::squaredDistanceTo)).orElse(null);
        return golem != null;
    }

    @Override public boolean shouldContinue() {
        return zombie.isAlive() && golem != null && (golem.isAlive() || (timer >= 72 && timer < 100));
    }

    @Override public void start() {
        arrived = false; timer = 0; bites = 0;
        armR = null; armL = null; headP = null;
        // rage: red flashing (client mixin), fast and strong
        zombie.addStatusEffect(new StatusEffectInstance(StatusEffects.STRENGTH, 600, 1, false, false, false));
        zombie.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, 600, 2, false, false, false));
        sound(SoundEvents.ENTITY_RAVAGER_ROAR, 1.2f, 1.2f);
    }

    @Override public void tick() {
        if (timer < 52) zombie.getLookControl().lookAt(golem, 30f, 30f);
        if (!arrived) {
            if (zombie.squaredDistanceTo(golem) > 6.0) { zombie.getNavigation().startMovingTo(golem, 1.4); return; }
            arrived = true;
            zombie.getNavigation().stop();
            zombie.setAttacking(true);
            golem.setAiDisabled(true);
            ox = golem.getX(); oy = golem.getY(); oz = golem.getZ();
        }
        timer++;
        follow(armR, 1); follow(armL, -1); follow(headP, 0);
        if (timer % 12 == 0) sound(SoundEvents.ENTITY_ZOMBIE_AMBIENT, 1.5f, 0.4f);

        if (timer == 4 || timer == 8) hit();
        else if (timer == 12) ripArms();
        else if (timer == 22) hurlArms();
        else if (timer == 28) ripHead();
        else if (timer == 34 || timer == 40 || timer == 46) bite();
        else if (timer == 52) liftStart();
        else if (timer == 70) slamMid();
        else if (timer == 72) slam();
        else if (timer == 78) sound(SoundEvents.ENTITY_RAVAGER_ROAR, 1.5f, 0.8f);

        if (timer > 52 && timer < 70 && golem.isAlive()) liftAndSpin();
    }

    // ---- held parts ----------------------------------------------------------------
    private void follow(GolemPartEntity p, int side) {
        if (p == null) return;
        float yaw = zombie.getYaw();
        if (p.getPartType() == 0) {
            boolean eating = timer >= 33;
            Vec3d f = Vec3d.fromPolar(0f, yaw);
            double fwd = eating ? 0.35 : 0.6, c = eating ? 1.75 : 1.45;
            p.refreshPositionAndAngles(zombie.getX() + f.x * fwd, zombie.getY() + c - 0.3, zombie.getZ() + f.z * fwd, yaw + 180f, 0f);
        } else {
            double j = (timer >= 12 && timer < 22) ? 0.14 : 0; // wrenching it loose
            Vec3d f = Vec3d.fromPolar(0f, yaw + side * 40f);
            p.refreshPositionAndAngles(zombie.getX() + f.x * 0.9 + (zombie.getRandom().nextDouble() - 0.5) * j,
                    zombie.getY() + 1.15 + (zombie.getRandom().nextDouble() - 0.5) * j,
                    zombie.getZ() + f.z * 0.9 + (zombie.getRandom().nextDouble() - 0.5) * j, yaw, 0f);
        }
        p.setVelocity(Vec3d.ZERO);
    }

    private GolemPartEntity spawnPart(int type) {
        GolemPartEntity p = new GolemPartEntity(ModEntities.GOLEM_PART, world());
        p.setPartType(type);
        p.setHeld(true);
        world().spawnEntity(p);
        return p;
    }

    private void mark(EquipmentSlot slot) {
        golem.equipStack(slot, new ItemStack(Items.BARRIER)); // client hides that part of the real golem model
        golem.setEquipmentDropChance(slot, 0f);
    }

    private void hit() {
        zombie.swingHand(Hand.MAIN_HAND);
        sound(SoundEvents.ENTITY_IRON_GOLEM_HURT, 1f, 0.7f);
        particles(ParticleTypes.ELECTRIC_SPARK, 20, 0.1);
        particles(ParticleTypes.CRIT, 15, 0.3);
    }

    private void tearFx() {
        sound(SoundEvents.ENTITY_ZOMBIE_ATTACK_IRON_DOOR, 1.5f, 0.6f);
        sound(SoundEvents.BLOCK_CHAIN_BREAK, 1.5f, 0.5f);
        sound(SoundEvents.ENTITY_IRON_GOLEM_DAMAGE, 1.5f, 0.5f);
        particles(ParticleTypes.LAVA, 40, 0.3);
        particles(ParticleTypes.FLAME, 30, 0.15);
        particles(ParticleTypes.LARGE_SMOKE, 15, 0.05);
        particles(ParticleTypes.EXPLOSION, 1, 0);
    }

    private void ripArms() {
        mark(EquipmentSlot.MAINHAND);
        mark(EquipmentSlot.OFFHAND);
        zombie.swingHand(Hand.MAIN_HAND);
        zombie.swingHand(Hand.OFF_HAND);
        tearFx();
        armR = spawnPart(1);
        armL = spawnPart(1);
        follow(armR, 1); follow(armL, -1);
    }

    private void hurlArms() {
        zombie.swingHand(Hand.MAIN_HAND);
        sound(SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, 1.5f, 0.5f);
        sound(SoundEvents.ENTITY_PLAYER_ATTACK_STRONG, 1.5f, 0.6f);
        release(armR, 50f); release(armL, -50f);
        armR = null; armL = null;
    }

    private void release(GolemPartEntity p, float degrees) {
        p.setHeld(false);
        p.setVelocity(Vec3d.fromPolar(-30f, zombie.getYaw() + degrees).multiply(1.6));
        p.velocityModified = true;
    }

    private void ripHead() {
        mark(EquipmentSlot.HEAD);
        zombie.swingHand(Hand.MAIN_HAND);
        tearFx();
        headP = spawnPart(0);
        follow(headP, 0);
    }

    private void bite() {
        if (headP == null) return;
        bites++;
        zombie.swingHand(Hand.MAIN_HAND);
        sound(SoundEvents.ENTITY_GENERIC_EAT, 1.5f, 0.6f);
        world().spawnParticles(new ItemStackParticleEffect(ParticleTypes.ITEM, new ItemStack(Items.IRON_INGOT)),
                zombie.getX(), zombie.getEyeY(), zombie.getZ(), 15, 0.2, 0.1, 0.2, 0.1);
        headP.setBites(bites);
        if (bites >= 3) { headP.discard(); headP = null; }
    }

    // ---- the crazy finale: lift, spin, slam ---------------------------------------------------
    private void liftStart() {
        golem.setNoGravity(true);
        sound(SoundEvents.ENTITY_RAVAGER_ROAR, 1.5f, 0.7f);
        sound(SoundEvents.BLOCK_CHAIN_BREAK, 1.5f, 0.4f);
        particles(ParticleTypes.LARGE_SMOKE, 20, 0.05);
    }

    private void liftAndSpin() {
        double t = Math.min(1.0, (timer - 52) / 8.0); // rises in 8 ticks
        double x = ox + (zombie.getX() - ox) * t;
        double y = oy + (zombie.getY() + 2.3 - oy) * t;
        double z = oz + (zombie.getZ() - oz) * t;
        float yaw = timer * 70f; // spinning
        golem.refreshPositionAndAngles(x, y, z, yaw, 0f);
        golem.setBodyYaw(yaw); golem.setHeadYaw(yaw);
        golem.setVelocity(Vec3d.ZERO);
        if (timer % 3 == 0) particles(ParticleTypes.ELECTRIC_SPARK, 6, 0.2);
    }

    private void slamMid() {
        golem.refreshPositionAndAngles(ox, oy + 1.2, oz, 0f, 0f);
        golem.setVelocity(Vec3d.ZERO);
    }

    private void slam() {
        golem.refreshPositionAndAngles(ox, oy, oz, 0f, 0f);
        golem.setNoGravity(false);
        golem.setAiDisabled(false);
        ServerWorld w = world();
        w.spawnParticles(ParticleTypes.EXPLOSION_EMITTER, ox, oy + 0.5, oz, 2, 0.3, 0.1, 0.3, 0);
        for (int i = 0; i < 24; i++) {
            double a = i * Math.PI / 12;
            for (double r = 1.5; r <= 4.0; r += 1.25)
                w.spawnParticles(new BlockStateParticleEffect(ParticleTypes.BLOCK, Blocks.IRON_BLOCK.getDefaultState()),
                        ox + Math.cos(a) * r, oy + 0.1, oz + Math.sin(a) * r, 4, 0.1, 0.1, 0.1, 0.25);
        }
        w.spawnParticles(ParticleTypes.LAVA, ox, oy + 1, oz, 60, 0.6, 0.6, 0.6, 0.5);
        w.spawnParticles(ParticleTypes.FLAME, ox, oy + 1, oz, 40, 0.6, 0.6, 0.6, 0.2);
        sound(SoundEvents.ENTITY_GENERIC_EXPLODE.value(), 1.5f, 0.8f);
        sound(SoundEvents.BLOCK_ANVIL_LAND, 1.5f, 0.5f);
        sound(SoundEvents.ENTITY_IRON_GOLEM_DEATH, 1.5f, 0.5f);
        golem.damage(w.getDamageSources().mobAttack(zombie), 1000f);
    }

    private void particles(ParticleEffect p, int n, double speed) {
        world().spawnParticles(p, golem.getX(), golem.getBodyY(0.6), golem.getZ(), n, 0.4, 0.6, 0.4, speed);
        world().spawnParticles(new BlockStateParticleEffect(ParticleTypes.BLOCK, Blocks.IRON_BLOCK.getDefaultState()),
                golem.getX(), golem.getBodyY(0.6), golem.getZ(), n, 0.4, 0.6, 0.4, 0.1);
    }

    private void sound(SoundEvent s, float vol, float pitch) {
        world().playSound(null, BlockPos.ofFloored(zombie.getX(), zombie.getY(), zombie.getZ()), s, SoundCategory.HOSTILE, vol, pitch);
    }

    @Override public void stop() {
        if (armR != null) armR.discard();
        if (armL != null) armL.discard();
        if (headP != null) headP.discard();
        armR = null; armL = null; headP = null;
        zombie.setAttacking(false);
        zombie.removeStatusEffect(StatusEffects.STRENGTH);
        zombie.removeStatusEffect(StatusEffects.SPEED);
        if (golem != null && golem.isAlive()) {
            golem.setNoGravity(false);
            golem.setAiDisabled(false);
            golem.equipStack(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            golem.equipStack(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
            golem.equipStack(EquipmentSlot.HEAD, ItemStack.EMPTY);
        }
        golem = null;
        nextAllowed = zombie.getWorld().getTime() + 1200;
    }
}
