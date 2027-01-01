package com.example.guardian;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;

// Flight angles are eased every tick and interpolated every frame, so rotation stays smooth
public final class Tilt {
    public static final class Pose {
        private float oldPitch, pitch, oldRoll, roll, oldWeight, weight, speed;

        public float pitch(float t) { return Mth.lerp(t, oldPitch, pitch); }
        public float roll(float t) { return Mth.lerp(t, oldRoll, roll); }
        public float weight(float t) { return Mth.lerp(t, oldWeight, weight); }
        public float speed() { return speed; }
    }

    private static final Map<Integer, Pose> POSES = new HashMap<>();

    public static Pose get(int id) {
        return POSES.get(id);
    }

    public static void tick(Minecraft client) {
        if (client.level == null) {
            POSES.clear();
            return;
        }
        for (var e : client.level.players()) {
            Pose p = POSES.computeIfAbsent(e.getId(), id -> new Pose());
            p.oldPitch = p.pitch;
            p.oldRoll = p.roll;
            p.oldWeight = p.weight;

            boolean flying = GuardianClient.flying(e.getId());
            double dx = e.getX() - e.xo, dy = e.getY() - e.yo, dz = e.getZ() - e.zo;
            double yaw = Math.toRadians(e.getYRot());
            double forward = -Math.sin(yaw) * dx + Math.cos(yaw) * dz;
            double side = Math.cos(yaw) * dx + Math.sin(yaw) * dz;
            double flat = Math.sqrt(dx * dx + dz * dz);
            double speed = Math.sqrt(flat * flat + dy * dy);

            double pitch = 0, roll = 0;
            if (flying) {
                pitch = (90 - Math.toDegrees(Math.atan2(dy, flat))) * Math.min(1, speed / 1.5)
                        * (forward < -0.05 ? -0.3 : 1);
                roll = Mth.clamp(side * 20, -30, 30);
            }
            p.pitch += (float) (pitch - p.pitch) * 0.15F;
            p.roll += (float) (roll - p.roll) * 0.12F;
            p.weight += ((flying ? 1 : 0) - p.weight) * 0.2F;
            p.speed += ((float) speed - p.speed) * 0.2F;
        }
    }
}
