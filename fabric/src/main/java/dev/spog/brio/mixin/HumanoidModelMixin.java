package dev.spog.brio.mixin;

import dev.spog.brio.Animator;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The player body and its armor layers all pose through HumanoidModel#setupAnim with the same render state,
 * so posing here keeps armor, held items, sleeves and the hat in sync with the animation.
 */
@Mixin(HumanoidModel.class)
abstract class HumanoidModelMixin {
    @Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V", at = @At("TAIL"))
    private void brio$animate(HumanoidRenderState state, CallbackInfo ci) {
        if (state instanceof AvatarRenderState avatar) {
            Animator.apply((HumanoidModel<?>) (Object) this, avatar.id, state.ageInTicks);
        }
    }
}
