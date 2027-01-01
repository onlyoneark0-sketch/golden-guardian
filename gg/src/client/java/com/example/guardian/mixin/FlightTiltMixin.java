package com.example.guardian.mixin;

import com.example.guardian.GuardianClient;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// Tilts the whole body to match velocity
@Mixin(AvatarRenderer.class)
public class FlightTiltMixin {
    @Inject(method = "setupRotations(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;"
            + "Lcom/mojang/blaze3d/vertex/PoseStack;FF)V", at = @At("TAIL"))
    private void guardian$tilt(AvatarRenderState state, PoseStack stack, float bodyRot, float scale,
            CallbackInfo ci) {
        if (!GuardianClient.posing(state)) return;
        var entity = Minecraft.getInstance().level.getEntity(state.id);
        if (entity == null) return;

        double dx = entity.getX() - entity.xo;
        double dy = entity.getY() - entity.yo;
        double dz = entity.getZ() - entity.zo;
        double yaw = Math.toRadians(bodyRot);
        double forward = -Math.sin(yaw) * dx + Math.cos(yaw) * dz;
        double side = Math.cos(yaw) * dx + Math.sin(yaw) * dz;
        double flat = Math.sqrt(dx * dx + dz * dz);
        double amount = Math.min(1, Math.sqrt(flat * flat + dy * dy) / 1.2);
        // 0 = upright, 90 = level, more = diving
        double tilt = (90 - Math.toDegrees(Math.atan2(dy, flat))) * amount * (forward < -0.05 ? -0.3 : 1);
        double roll = Math.max(-35, Math.min(35, side * 30));

        stack.translate(0.0F, 0.9F, 0.0F);
        stack.mulPose(new Matrix4f()
                .rotateX((float) Math.toRadians(-tilt))
                .rotateZ((float) Math.toRadians(roll)));
        stack.translate(0.0F, -0.9F, 0.0F);
    }
}
