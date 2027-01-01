package com.example.guardian;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

public class GuardianClient implements ClientModInitializer {
    private static final String[] IDS = {"toggle", "beam", "nova", "lift", "slam", "shield", "menu", "frames"};
    private static final String[] LABELS = {"", "Light beam", "Solar burst", "Lift", "Slam", "Shield"};
    private static final int[] MAX = {10, 20, 200, 100, 120, 400};
    private static final StatusPayload OFF = new StatusPayload(false, false, new int[7]);
    private static StatusPayload status = OFF;
    private static Vec3 velocity = Vec3.ZERO;
    private static int charge;
    private static int dive;
    private static final boolean[] HELD = new boolean[8];
    private static int impact = 99;
    private static int shake;
    private static boolean frames = true;

    @Override
    public void onInitializeClient() {
        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath("golden-guardian", "powers"));
        int[] codes = {InputConstants.KEY_G, InputConstants.KEY_R, InputConstants.KEY_V, InputConstants.KEY_B,
                InputConstants.KEY_J, InputConstants.KEY_K, InputConstants.KEY_H, InputConstants.KEY_U};
        KeyMapping[] keys = new KeyMapping[IDS.length];
        for (int i = 0; i < IDS.length; i++) {
            keys[i] = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                    "key.golden-guardian." + IDS[i], InputConstants.Type.KEYBOARD, codes[i], category));
        }

        ClientPlayNetworking.registerGlobalReceiver(StatusPayload.TYPE, (payload, context) -> status = payload);
        ClientPlayNetworking.registerGlobalReceiver(FxPayload.TYPE, (payload, context) -> {
            Effects.add(payload);
            var me = context.client().player;
            int kind = payload.kind();
            if (me != null && payload.entity() == me.getId()
                    && (kind == FxPayload.NOVA || kind == FxPayload.SLAM || kind == FxPayload.BOOM)) {
                impact = 0;
                shake = 10;
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            status = OFF;
            Effects.clear();
        });
        LevelRenderEvents.COLLECT_SUBMITS.register(Effects::render);
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("golden-guardian", "hud"),
                (graphics, delta) -> drawHud(graphics, keys));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            for (int i = 0; i < keys.length; i++) {
                // Beam (1) and lift (3) last for as long as the key is held
                if (i == 1 || i == 3) {
                    while (keys[i].consumeClick()) { }
                    boolean down = client.player != null && keys[i].isDown();
                    if (down != HELD[i]) {
                        HELD[i] = down;
                        if (client.player != null) {
                            ClientPlayNetworking.send(new PowerPayload(down ? i : (i == 1 ? 8 : 9)));
                        }
                    }
                    continue;
                }
                while (keys[i].consumeClick()) {
                    if (client.player == null) continue;
                    if (IDS[i].equals("menu")) client.gui.setScreen(new PowerMenuScreen());
                    else if (IDS[i].equals("frames")) frames = !frames;
                    else if (IDS[i].equals("slam")) {
                        if (status.active() && status.cooldowns()[4] == 0 && dive == 0) {
                            ClientPlayNetworking.send(new PowerPayload(7));
                            dive = 1;
                        }
                    } else ClientPlayNetworking.send(new PowerPayload(i));
                }
            }
            if (!client.isPaused()) {
                Effects.tick();
                if (impact < 99) impact++;
                if (client.player != null) {
                    if (dive > 0) dive(client.player);
                    else fly(client, client.player);
                    shake(client.player);
                    Tilt.tick(client);
                }
            }
        });
    }

    // Ground slam: drop straight down, then tell the server on landing
    private static void dive(LocalPlayer player) {
        if (player.onGround()) {
            ClientPlayNetworking.send(new PowerPayload(4));
            dive = 0;
            velocity = Vec3.ZERO;
            return;
        }
        dive = status.active() && dive < 100 ? dive + 1 : 0;
        player.setDeltaMovement(0, -3.5, 0);
    }

    // Camera jolt; the offsets cancel out so your aim ends where it began
    private static void shake(LocalPlayer player) {
        if (shake <= 0) return;
        float jolt = (shake % 2 == 0 ? 1 : -1) * 2.0F;
        player.setXRot(player.getXRot() + jolt);
        shake--;
    }

    // Momentum flight: speed eases toward where you steer, and sprinting builds up to supersonic
    private static void fly(Minecraft client, LocalPlayer player) {
        if (!status.active() || !player.getAbilities().flying) {
            velocity = player.getDeltaMovement();
            charge = 0;
            return;
        }
        var o = client.options;
        double forward = (o.keyUp.isDown() ? 1 : 0) - (o.keyDown.isDown() ? 1 : 0);
        double strafe = (o.keyLeft.isDown() ? 1 : 0) - (o.keyRight.isDown() ? 1 : 0);
        double rise = (o.keyJump.isDown() ? 1 : 0) - (o.keyShift.isDown() ? 1 : 0);

        Vec3 look = player.getLookAngle();
        double yaw = Math.toRadians(player.getYRot());
        Vec3 left = new Vec3(Math.cos(yaw), 0, Math.sin(yaw));
        Vec3 wish = look.scale(forward).add(left.scale(strafe)).add(0, rise, 0);
        if (wish.lengthSqr() > 1) wish = wish.normalize();

        boolean boosting = forward > 0 && (o.keySprint.isDown() || player.isSprinting())
                && !player.horizontalCollision;
        int before = charge;
        charge = boosting ? Math.min(charge + 1, 60) : Math.max(charge - 4, 0);
        if (before < 60 && charge == 60) ClientPlayNetworking.send(new PowerPayload(6));

        double speed = 1.1 + (charge / 60.0) * (charge / 60.0) * 4.9;
        velocity = velocity.lerp(wish.scale(speed), 0.1);
        player.setYBodyRot(player.getYRot());
        player.setDeltaMovement(velocity);
    }

    public static boolean flying(int id) {
        var client = Minecraft.getInstance();
        if (client.level == null || client.player == null) return false;
        if (id == client.player.getId()) {
            return status.active() && client.player.getAbilities().flying;
        }
        var other = client.level.getEntity(id);
        return other != null && !other.onGround() && Effects.powered(id);
    }

    private static void drawHud(GuiGraphicsExtractor graphics, KeyMapping[] keys) {
        if (!status.active()) return;
        // Soft light bleeding in from the screen edges while powers are firing
        if (HELD[1] || impact < 20) {
            int w = graphics.guiWidth(), h = graphics.guiHeight();
            int strength = HELD[1] ? 70 : (20 - impact) * 5;
            int glow = (strength << 24) | 0xFFD23F;
            graphics.fillGradient(0, 0, w, h / 3, glow, 0x00FFD23F);
            graphics.fillGradient(0, h - h / 3, w, h, 0x00FFD23F, glow);
        }
        if (frames) impactFrame(graphics);
        var font = Minecraft.getInstance().font;
        graphics.fill(4, 40, 140, 136, 0x90000000);
        graphics.fill(4, 40, 140, 42, 0xFFFFD23F);
        graphics.text(font, "GOLDEN GUARDIAN", 9, 46, 0xFFFFD23F);
        for (int i = 1; i < 6; i++) {
            int y = 45 + i * 14;
            int wait = status.cooldowns()[i];
            String label = i == 3 && status.holding() ? "Release: throw" : LABELS[i];
            String time = wait > 0 ? " " + (wait + 19) / 20 + "s" : "";
            graphics.text(font, "[" + keys[i].getTranslatedKeyMessage().getString() + "] " + label + time,
                    9, y, wait > 0 ? 0xFF999999 : 0xFFFFFFFF);
            graphics.fill(9, y + 10, 9 + 126 * (MAX[i] - wait) / MAX[i], y + 11, 0xFFFFD23F);
        }
        // Boost meter
        graphics.fill(9, 130, 135, 133, 0x80FFFFFF);
        graphics.fill(9, 130, 9 + 126 * charge / 60, 133, charge == 60 ? 0xFFFFFFFF : 0xFFFF9A1F);
    }

    // One white frame, one dark frame with speed lines, then a short gold fade
    private static void impactFrame(GuiGraphicsExtractor graphics) {
        if (impact >= 8) return;
        int w = graphics.guiWidth(), h = graphics.guiHeight();
        if (impact < 2) {
            graphics.fill(0, 0, w, h, 0xE0FFFFFF);
        } else if (impact < 4) {
            graphics.fill(0, 0, w, h, 0xD0100800);
            int reach = (int) Math.hypot(w, h) / 2;
            for (int i = 0; i < 48; i++) {
                double a = i * Math.PI / 24 + (i % 3) * 0.04;
                for (int r = reach / 5 + (i * 37 % 40); r < reach; r += 5) {
                    int x = w / 2 + (int) (Math.cos(a) * r);
                    int y = h / 2 + (int) (Math.sin(a) * r);
                    int size = 1 + r * 5 / reach;
                    graphics.fill(x, y, x + size, y + size, i % 2 == 0 ? 0xFFFFD23F : 0xFFFFFFFF);
                }
            }
        } else {
            graphics.fill(0, 0, w, h, ((8 - impact) * 24 << 24) | 0xFFD23F);
        }
    }
}
