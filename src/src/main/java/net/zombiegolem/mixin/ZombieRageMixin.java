package net.zombiegolem.mixin;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.ZombieEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Raging zombies (Strength effect from this mod) flash red. */
@Mixin(LivingEntityRenderer.class)
public abstract class ZombieRageMixin {
    @Inject(method = "getOverlay", at = @At("HEAD"), cancellable = true)
    private static void zg$rage(LivingEntity e, float white, CallbackInfoReturnable<Integer> cir) {
        if (e instanceof ZombieEntity && e.hasStatusEffect(StatusEffects.STRENGTH)) {
            cir.setReturnValue(OverlayTexture.packUv(OverlayTexture.getU(0f), OverlayTexture.getV(((e.age / 3) % 2) == 0)));
        }
    }
}
