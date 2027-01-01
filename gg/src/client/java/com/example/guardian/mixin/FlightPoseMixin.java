package com.example.guardian.mixin;

import com.example.guardian.Tilt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HumanoidModel.class)
public class FlightPoseMixin {
    @Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V",
            at = @At("TAIL"))
    private void guardian$flightPose(HumanoidRenderState state, CallbackInfo ci) {
        if (!(state instanceof AvatarRenderState avatar)) return;
        Tilt.Pose pose = Tilt.get(avatar.id);
        if (pose == null || pose.weight(1) < 0.01F) return;
        HumanoidModel<?> model = (HumanoidModel<?>) (Object) this;
        float w = pose.weight(Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false));

        float amount = Math.min(1.0F, pose.speed() / 2.0F);
        float trail = amount * 0.3F;
        float wave = Mth.sin(state.ageInTicks * 0.2F) * 0.07F;

        // Arms are held still at the sides: no swinging
        model.rightArm.xRot = Mth.lerp(w, model.rightArm.xRot, trail);
        model.rightArm.yRot = Mth.lerp(w, model.rightArm.yRot, 0.0F);
        model.rightArm.zRot = Mth.lerp(w, model.rightArm.zRot, 0.07F);
        model.leftArm.xRot = Mth.lerp(w, model.leftArm.xRot, trail);
        model.leftArm.yRot = Mth.lerp(w, model.leftArm.yRot, 0.0F);
        model.leftArm.zRot = Mth.lerp(w, model.leftArm.zRot, -0.07F);
        // Legs trail behind with a gentle sway
        model.rightLeg.xRot = Mth.lerp(w, model.rightLeg.xRot, trail - wave);
        model.leftLeg.xRot = Mth.lerp(w, model.leftLeg.xRot, trail + wave);
    }
}
