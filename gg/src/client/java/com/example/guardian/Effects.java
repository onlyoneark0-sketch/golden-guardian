package com.example.guardian;

import java.util.ArrayList;
import java.util.List;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

// All shapes are our own polygons: tubes, rings, stars and crystals
public final class Effects {
    private static final List<Fx> LIST = new ArrayList<>();

    private static final class Fx {
        final FxPayload data;
        final int life;
        int age;

        Fx(FxPayload data) {
            this.data = data;
            this.life = switch (data.kind()) {
                case FxPayload.AURA -> 11;
                case FxPayload.BEAM -> 2;
                case FxPayload.HOLD -> 3;
                case FxPayload.SHIELD -> 6;
                case FxPayload.STAR -> 28;
                default -> 16;
            };
        }
    }

    public static void add(FxPayload data) {
        // Replace the previous frame of effects that follow a player
        if (data.kind() == FxPayload.AURA || data.kind() == FxPayload.BEAM || data.kind() == FxPayload.SHIELD) {
            LIST.removeIf(f -> f.data.kind() == data.kind() && f.data.entity() == data.entity());
        }
        LIST.add(new Fx(data));
    }

    public static void tick() {
        LIST.removeIf(f -> ++f.age >= f.life);
    }

    public static void clear() {
        LIST.clear();
    }

    public static boolean powered(int id) {
        return LIST.stream().anyMatch(f -> f.data.kind() == FxPayload.AURA && f.data.entity() == id);
    }

    public static void render(LevelRenderContext context) {
        var client = Minecraft.getInstance();
        if (LIST.isEmpty() || client.level == null) return;
        Vec3 camera = context.levelState().cameraRenderState.pos;
        float partial = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        List<Fx> frame = List.copyOf(LIST);
        context.submitNodeCollector().submitCustomGeometry(new PoseStack(), RenderTypes.debugQuads(),
                (pose, buffer) -> {
                    Draw draw = new Draw(pose, buffer, camera);
                    for (Fx f : frame) shape(draw, f, f.age + partial, partial);
                });
    }

    private static void shape(Draw d, Fx f, float time, float partial) {
        var client = Minecraft.getInstance();
        Entity owner = client.level.getEntity(f.data.entity());
        Vec3 at = f.data.from();
        double fade = Math.max(0, 1 - time / f.life);
        Vec3 up = new Vec3(0, 1, 0);

        switch (f.data.kind()) {
            case FxPayload.AURA -> {
                if (owner == null || (owner == client.player && client.options.getCameraType().isFirstPerson())) return;
                Vec3 feet = owner.getPosition(partial);
                double spin = (client.level.getGameTime() + partial) * 0.08;
                d.ring(feet.add(0, 0.05, 0), up, 0.9, 0.12, 8, spin, 0x90FFD23F);
                d.ring(feet.add(0, 2.3, 0), up, 0.35, 0.07, 16, 0, 0xD0FFF3B0);
                Vec3 motion = owner.position().subtract(owner.xo, owner.yo, owner.zo);
                if (motion.length() > 0.5) {
                    Vec3 mid = feet.add(0, 0.9, 0);
                    d.tube(mid, mid.subtract(motion.scale(5)), 0.35, 0.02, 0x50FFD23F);
                }
            }
            case FxPayload.BEAM -> {
                Vec3 from = owner == null ? at : owner.getEyePosition(partial).add(0, -0.35, 0);
                Vec3 dir = f.data.to().subtract(from).normalize();
                from = from.add(dir.scale(0.8));
                d.tube(from, f.data.to(), 0.08, 0.08, 0xFFFFFFF0);
                d.tube(from, f.data.to(), 0.22, 0.22, 0x80FFD23F);
                d.tube(from, f.data.to(), 0.4, 0.4, 0x30FF9A1F);
                d.star(f.data.to().subtract(dir.scale(0.1)), dir, 1.1, 8, time * 0.6, 0xC0FFF3B0);
            }
            case FxPayload.NOVA -> {
                double r = 1 + time * 0.8;
                d.star(at.add(0, 0.1, 0), up, r, 12, time * 0.1, color(0xFFD23F, fade * 0.7));
                d.ring(at.add(0, 1, 0), up, r, 0.4, 32, 0, color(0xFFFFFF, fade));
            }
            case FxPayload.SLAM -> {
                for (int i = 0; i < 3; i++) {
                    d.ring(at.add(0, 0.1 + i * 0.3, 0), up, Math.max(0.1, time * 0.6 - i), 0.5, 7, i,
                            color(0xFF9A1F, fade));
                }
            }
            case FxPayload.HOLD -> {
                d.tube(at, f.data.to(), 0.03, 0.03, 0xC0FFF3B0);
                d.ring(f.data.to(), up, 0.9, 0.08, 6, time * 0.3, 0xC0FFD23F);
                d.ring(f.data.to(), new Vec3(1, 0, 0), 0.9, 0.08, 6, -time * 0.3, 0x90FF9A1F);
            }
            case FxPayload.SHIELD -> {
                if (owner == null) return;
                Vec3 mid = owner.getPosition(partial).add(0, 1, 0);
                double spin = (client.level.getGameTime() + partial) * 0.05;
                for (int i = 0; i < 4; i++) {
                    double a = spin + i * Math.PI / 4;
                    d.ring(mid, new Vec3(Math.cos(a), 0, Math.sin(a)), 1.6, 0.05, 24, 0, 0x80FFD23F);
                }
                d.ring(mid, up, 1.6, 0.1, 24, 0, 0xB0FFF3B0);
            }
            case FxPayload.STAR -> {
                // A crystal falls for 20 ticks, then bursts
                if (time < 20) {
                    Vec3 p = at.add(0, 30 * (1 - time / 20.0), 0);
                    d.crystal(p, 1.2, time * 0.3, 0xF0FFF3B0);
                    d.tube(p, p.add(0, 7, 0), 0.5, 0.02, 0x60FFD23F);
                    d.star(at.add(0, 0.1, 0), up, 6, 6, time * 0.1, 0x50FF9A1F);
                } else {
                    double t = (time - 20) / 8.0;
                    d.ring(at.add(0, 0.2, 0), up, 6 * t + 0.5, 0.8, 24, 0, color(0xFFD23F, 1 - t));
                    d.tube(at, at.add(0, 20, 0), 2 * (1 - t), 2 * (1 - t), color(0xFFFFF0, (1 - t) * 0.6));
                }
            }
            case FxPayload.BOOM -> {
                Vec3 dir = f.data.to();
                d.ring(at, dir, 1 + time * 0.7, 0.5, 32, 0, color(0xFFFFFF, fade));
                d.ring(at.subtract(dir.scale(1.5)), dir, 0.5 + time * 0.4, 0.3, 32, 0, color(0xFFD23F, fade));
            }
            default -> { }
        }
    }

    private static int color(int rgb, double alpha) {
        return ((int) (Math.max(0, Math.min(1, alpha)) * 255) << 24) | rgb;
    }

    private record Draw(PoseStack.Pose pose, VertexConsumer buffer, Vec3 camera) {
        void vertex(Vec3 p, int color) {
            buffer.addVertex(pose, (float) (p.x - camera.x), (float) (p.y - camera.y), (float) (p.z - camera.z))
                    .setColor(color);
        }

        void quad(Vec3 a, Vec3 b, Vec3 c, Vec3 e, int color) {
            vertex(a, color);
            vertex(b, color);
            vertex(c, color);
            vertex(e, color);
        }

        // Point on a circle facing along normal
        private Vec3 around(Vec3 normal, double radius, double angle) {
            Vec3 n = normal.normalize();
            Vec3 a = n.cross(Math.abs(n.y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).normalize();
            Vec3 b = n.cross(a);
            return a.scale(Math.cos(angle) * radius).add(b.scale(Math.sin(angle) * radius));
        }

        void ring(Vec3 center, Vec3 normal, double radius, double width, int sides, double spin, int color) {
            for (int i = 0; i < sides; i++) {
                double a = spin + i * Math.PI * 2 / sides;
                double b = spin + (i + 1) * Math.PI * 2 / sides;
                quad(center.add(around(normal, radius, a)), center.add(around(normal, radius, b)),
                        center.add(around(normal, radius + width, b)), center.add(around(normal, radius + width, a)),
                        color);
            }
        }

        void tube(Vec3 from, Vec3 to, double startRadius, double endRadius, int color) {
            Vec3 axis = to.subtract(from);
            for (int i = 0; i < 8; i++) {
                double a = i * Math.PI / 4;
                double b = (i + 1) * Math.PI / 4;
                quad(from.add(around(axis, startRadius, a)), from.add(around(axis, startRadius, b)),
                        to.add(around(axis, endRadius, b)), to.add(around(axis, endRadius, a)), color);
            }
        }

        void star(Vec3 center, Vec3 normal, double radius, int points, double spin, int color) {
            for (int i = 0; i < points; i++) {
                double a = spin + i * Math.PI * 2 / points;
                double half = Math.PI / points;
                quad(center, center.add(around(normal, radius * 0.4, a - half)),
                        center.add(around(normal, radius, a)),
                        center.add(around(normal, radius * 0.4, a + half)), color);
            }
        }

        void crystal(Vec3 c, double size, double spin, int color) {
            Vec3 top = c.add(0, size * 1.6, 0);
            Vec3 bottom = c.add(0, -size * 1.6, 0);
            for (int i = 0; i < 5; i++) {
                Vec3 a = c.add(around(new Vec3(0, 1, 0), size, spin + i * Math.PI * 0.4));
                Vec3 b = c.add(around(new Vec3(0, 1, 0), size, spin + (i + 1) * Math.PI * 0.4));
                quad(top, a, b, top, color);
                quad(bottom, b, a, bottom, color);
            }
        }
    }
}
