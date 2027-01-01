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
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

public class GuardianClient implements ClientModInitializer {
    private static final String[] IDS = {"toggle", "beam", "nova", "lift", "starfall", "slam", "shield", "menu"};
    private static final String[] LABELS = {"", "Light beam", "Solar nova", "Lift", "Starfall", "Slam", "Shield"};
    private static final int[] MAX = {10, 20, 200, 100, 160, 120, 400};
    private static final StatusPayload OFF = new StatusPayload(false, false, new int[7]);
    private static StatusPayload status = OFF;
    private static Vec3 velocity = Vec3.ZERO;
    private static int charge;

    @Override
    public void onInitializeClient() {
        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath("golden-guardian", "powers"));
        int[] codes = {InputConstants.KEY_G, InputConstants.KEY_R, InputConstants.KEY_V, InputConstants.KEY_B,
                InputConstants.KEY_N, InputConstants.KEY_J, InputConstants.KEY_K, InputConstants.KEY_H};
        KeyMapping[] keys = new KeyMapping[IDS.length];
        for (int i = 0; i < IDS.length; i++) {
            keys[i] = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                    "key.golden-guardian." + IDS[i], InputConstants.Type.KEYBOARD, codes[i], category));
        }

        ClientPlayNetworking.registerGlobalReceiver(StatusPayload.TYPE, (payload, context) -> status = payload);
        ClientPlayNetworking.registerGlobalReceiver(FxPayload.TYPE, (payload, context) -> Effects.add(payload));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            status = OFF;
            Effects.clear();
        });
        LevelRenderEvents.COLLECT_SUBMITS.register(Effects::render);
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("golden-guardian", "hud"),
                (graphics, delta) -> drawHud(graphics, keys));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            for (int i = 0; i < keys.length; i++) {
                while (keys[i].consumeClick()) {
                    if (client.player == null) continue;
                    if (IDS[i].equals("menu")) client.gui.setScreen(new PowerMenuScreen());
                    else ClientPlayNetworking.send(new PowerPayload(i));
                }
            }
            if (!client.isPaused()) {
                Effects.tick();
                if (client.player != null) fly(client, client.player);
            }
        });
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
        charge = boosting ? Math.min(charge + 1, 80) : Math.max(charge - 4, 0);
        if (before < 80 && charge == 80) ClientPlayNetworking.send(new PowerPayload(7));

        double speed = 0.6 + (charge / 80.0) * (charge / 80.0) * 2.4;
        velocity = velocity.lerp(wish.scale(speed), 0.12);
        player.setDeltaMovement(velocity);
    }

    public static boolean posing(Object state) {
        var client = Minecraft.getInstance();
        if (client.level == null || client.player == null || !(state instanceof AvatarRenderState avatar)) {
            return false;
        }
        if (avatar.id == client.player.getId()) {
            return status.active() && client.player.getAbilities().flying;
        }
        var other = client.level.getEntity(avatar.id);
        return other != null && !other.onGround() && Effects.powered(avatar.id);
    }

    private static void drawHud(GuiGraphicsExtractor graphics, KeyMapping[] keys) {
        if (!status.active()) return;
        var font = Minecraft.getInstance().font;
        graphics.fill(4, 40, 140, 160, 0x90000000);
        graphics.fill(4, 40, 140, 42, 0xFFFFD23F);
        graphics.text(font, "GOLDEN GUARDIAN", 9, 46, 0xFFFFD23F);
        for (int i = 1; i < 7; i++) {
            int y = 45 + i * 14;
            int wait = status.cooldowns()[i];
            String label = i == 3 && status.holding() ? "THROW" : LABELS[i];
            String time = wait > 0 ? " " + (wait + 19) / 20 + "s" : "";
            graphics.text(font, "[" + keys[i].getTranslatedKeyMessage().getString() + "] " + label + time,
                    9, y, wait > 0 ? 0xFF999999 : 0xFFFFFFFF);
            graphics.fill(9, y + 10, 9 + 126 * (MAX[i] - wait) / MAX[i], y + 11, 0xFFFFD23F);
        }
        // Boost meter
        graphics.fill(9, 154, 135, 157, 0x80FFFFFF);
        graphics.fill(9, 154, 9 + 126 * charge / 80, 157, charge == 80 ? 0xFFFFFFFF : 0xFFFF9A1F);
    }
}
