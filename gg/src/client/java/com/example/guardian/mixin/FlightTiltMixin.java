package com.example.guardian.mixin;

import com.example.guardian.Tilt;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AvatarRenderer.class)
public class FlightTiltMixin {
    @Inject(method = "setupRotations(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;"
            + "Lcom/mojang/blaze3d/vertex/PoseStack;FF)V", at = @At("TAIL"))
    private void guardian$tilt(AvatarRenderState state, PoseStack stack, float bodyRot, float scale,
            CallbackInfo ci) {
        Tilt.Pose pose = Tilt.get(state.id);
        if (pose == null || pose.weight(1) < 0.01F) return;
        float t = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
        stack.translate(0.0F, 0.9F, 0.0F);
        stack.mulPose(new Matrix4f()
                .rotateX((float) Math.toRadians(-pose.pitch(t)))
                .rotateZ((float) Math.toRadians(pose.roll(t))));
        stack.translate(0.0F, -0.9F, 0.0F);
    }
}
