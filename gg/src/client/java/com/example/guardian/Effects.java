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
                default -> 24;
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
                d.tube(from, f.data.to(), 0.22, 0.22, 0xFFFFFFF0);
                d.tube(from, f.data.to(), 0.55, 0.55, 0x80FFD23F);
                d.star(f.data.to().subtract(dir.scale(0.1)), dir, 2.8, 8, time * 0.6, 0xC0FFF3B0);
            }
            case FxPayload.NOVA -> {
                double r = 1 + time * 1.5;
                d.star(at.add(0, 0.1, 0), up, r, 16, time * 0.1, color(0xFFD23F, fade * 0.7));
                for (int i = 0; i < 4; i++) {
                    d.ring(at.add(0, 0.3 + i * 0.9, 0), up, Math.max(0.5, r - i * 1.5), 1.0, 40, 0,
                            color(0xFFFFFF, fade));
                }
                d.tube(at, at.add(0, 14, 0), 3 * fade, 1 * fade, color(0xFFF3B0, fade * 0.5));
            }
            case FxPayload.SLAM -> {
                double radius = f.data.to().x;
                double reach = radius * Math.min(1, time / 14.0);
                for (int i = 0; i < 4; i++) {
                    d.ring(at.add(0, 0.1 + i * 0.4, 0), up, Math.max(0.1, reach - i * radius * 0.1),
                            0.4 + radius * 0.05, 24, i, color(0xFF9A1F, fade));
                }
                for (int i = 0; i < 12; i++) {
                    double a = i * Math.PI / 6;
                    Vec3 base = at.add(Math.cos(a) * reach * 0.8, 0, Math.sin(a) * reach * 0.8);
                    d.tube(base, base.add(0, radius * 0.4 * fade, 0), 0.6, 0.02, color(0xFFD23F, fade));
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
                    d.ring(mid, new Vec3(Math.cos(a), 0, Math.sin(a)), 2.8, 0.1, 24, 0, 0x80FFD23F);
                }
                d.ring(mid, up, 2.8, 0.2, 24, 0, 0xB0FFF3B0);
            }
            case FxPayload.BOOM -> {
                Vec3 dir = f.data.to();
                for (int i = 0; i < 4; i++) {
                    d.ring(at.subtract(dir.scale(i * 2.5)), dir, 1 + time * (1.2 - i * 0.2), 1.0 - i * 0.18,
                            40, 0, color(i % 2 == 0 ? 0xFFFFFF : 0xFFD23F, fade));
                }
                d.tube(at, at.subtract(dir.scale(10)), 0.5, 1 + time * 0.4, color(0xFFF3B0, fade * 0.35));
                d.star(at, dir, 3 + time * 0.5, 14, time * 0.2, color(0xFFFFFF, fade * fade));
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

        private static int faded(int color, double amount) {
            return ((int) ((color >>> 24) * amount) << 24) | (color & 0xFFFFFF);
        }

        void ring(Vec3 center, Vec3 normal, double radius, double width, int sides, double spin, int color) {
            ringCore(center, normal, radius, width, sides, spin, color);
            for (double k : new double[] {0.8, 2.0}) {
                ringCore(center, normal, Math.max(0, radius - width * k), width * (1 + 2 * k), sides, spin,
                        faded(color, k < 1 ? 0.25 : 0.1));
            }
        }

        void tube(Vec3 from, Vec3 to, double startRadius, double endRadius, int color) {
            tubeCore(from, to, startRadius, endRadius, color);
            tubeCore(from, to, startRadius * 1.5, endRadius * 1.5, faded(color, 0.3));
            tubeCore(from, to, startRadius * 2.2, endRadius * 2.2, faded(color, 0.12));
        }

        void star(Vec3 center, Vec3 normal, double radius, int points, double spin, int color) {
            starCore(center, normal, radius, points, spin, color);
            starCore(center, normal, radius * 1.25, points, spin, faded(color, 0.25));
        }

        void ringCore(Vec3 center, Vec3 normal, double radius, double width, int sides, double spin, int color) {
            for (int i = 0; i < sides; i++) {
                double a = spin + i * Math.PI * 2 / sides;
                double b = spin + (i + 1) * Math.PI * 2 / sides;
                quad(center.add(around(normal, radius, a)), center.add(around(normal, radius, b)),
                        center.add(around(normal, radius + width, b)), center.add(around(normal, radius + width, a)),
                        color);
            }
        }

        void tubeCore(Vec3 from, Vec3 to, double startRadius, double endRadius, int color) {
            Vec3 axis = to.subtract(from);
            for (int i = 0; i < 8; i++) {
                double a = i * Math.PI / 4;
                double b = (i + 1) * Math.PI / 4;
                quad(from.add(around(axis, startRadius, a)), from.add(around(axis, startRadius, b)),
                        to.add(around(axis, endRadius, b)), to.add(around(axis, endRadius, a)), color);
            }
        }

        void starCore(Vec3 center, Vec3 normal, double radius, int points, double spin, int color) {
            for (int i = 0; i < points; i++) {
                double a = spin + i * Math.PI * 2 / points;
                double half = Math.PI / points;
                quad(center, center.add(around(normal, radius * 0.4, a - half)),
                        center.add(around(normal, radius, a)),
                        center.add(around(normal, radius * 0.4, a + half)), color);
            }
        }

        void crystalCore(Vec3 c, double size, double spin, int color) {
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
