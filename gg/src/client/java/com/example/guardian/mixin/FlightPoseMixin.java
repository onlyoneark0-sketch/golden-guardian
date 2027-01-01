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
        float sway = (float) Math.sin(state.ageInTicks * 0.12F) * 0.08F;

        if (fast(state)) {
            // Fast flight: one fist forward, legs trailing together
            model.rightArm.xRot = -3.0F;
            model.rightArm.zRot = 0.0F;
            model.leftArm.xRot = 0.2F;
            model.leftArm.zRot = -0.15F;
            model.rightLeg.xRot = 0.25F + sway;
            model.leftLeg.xRot = 0.35F - sway;
        } else {
            // Hover: arms held out, one knee raised
            model.rightArm.xRot = sway;
            model.rightArm.zRot = 0.45F + sway;
            model.leftArm.xRot = -sway;
            model.leftArm.zRot = -0.45F - sway;
            model.rightLeg.xRot = -0.35F;
            model.leftLeg.xRot = 0.15F + sway;
        }
    }

    private static boolean fast(HumanoidRenderState state) {
        var level = net.minecraft.client.Minecraft.getInstance().level;
        if (level == null || !(state instanceof net.minecraft.client.renderer.entity.state.AvatarRenderState a)) {
            return false;
        }
        var e = level.getEntity(a.id);
        return e != null && e.position().subtract(e.xo, e.yo, e.zo).length() > 0.7;
    }
}
