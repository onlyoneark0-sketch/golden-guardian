package com.example.guardian.mixin;

import com.example.guardian.GuardianClient;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HumanoidModel.class)
public class FlightPoseMixin {
    @Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V",
            at = @At("TAIL"))
    private void guardian$flightPose(HumanoidRenderState state, CallbackInfo ci) {
        if (!GuardianClient.posing(state)) return;
        HumanoidModel<?> model = (HumanoidModel<?>) (Object) this;
        var level = net.minecraft.client.Minecraft.getInstance().level;
        float speed = 0;
        if (level != null && state instanceof net.minecraft.client.renderer.entity.state.AvatarRenderState a) {
            var e = level.getEntity(a.id);
            if (e != null) speed = (float) e.position().subtract(e.xo, e.yo, e.zo).length();
        }
        // Hands stay at your sides; limbs trail further back and flutter more as you speed up
        float amount = Math.min(1.0F, speed / 1.5F);
        float trail = amount * 0.35F;
        float wave = (float) Math.sin(state.ageInTicks * (0.15F + amount * 0.35F)) * (0.05F + amount * 0.1F);

        model.rightArm.xRot = trail + wave;
        model.rightArm.yRot = 0.0F;
        model.rightArm.zRot = 0.07F;
        model.leftArm.xRot = trail - wave;
        model.leftArm.yRot = 0.0F;
        model.leftArm.zRot = -0.07F;
        model.rightLeg.xRot = trail - wave * 1.3F;
        model.leftLeg.xRot = trail + wave * 1.3F;
    }
}
