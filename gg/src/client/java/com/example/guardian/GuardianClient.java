package com.example.guardian;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

public class GuardianClient implements ClientModInitializer {
    private static final StatusPayload OFF = new StatusPayload(false, 0, 0, 0, false);
    private static StatusPayload status = OFF;
    private static int flash;

    @Override
    public void onInitializeClient() {
        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath("golden-guardian", "powers"));

        String[] names = {"toggle", "beam", "nova", "lift", "menu"};
        int[] codes = {InputConstants.KEY_G, InputConstants.KEY_R, InputConstants.KEY_V,
                InputConstants.KEY_B, InputConstants.KEY_H};
        KeyMapping[] keys = new KeyMapping[names.length];

        for (int i = 0; i < names.length; i++) {
            keys[i] = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                    "key.golden-guardian." + names[i], InputConstants.Type.KEYBOARD, codes[i], category));
        }

        ClientPlayNetworking.registerGlobalReceiver(StatusPayload.TYPE,
                (payload, context) -> {
                    if (payload.beam() > status.beam() || payload.nova() > status.nova()) flash = 12;
                    status = payload;
                });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> status = OFF);

        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("golden-guardian", "hud"),
                (graphics, delta) -> drawHud(graphics, keys));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (flash > 0) flash--;
            for (int i = 0; i < keys.length; i++) {
                while (keys[i].consumeClick()) {
                    if (client.player != null) {
                        if (i == 4) client.gui.setScreen(new PowerMenuScreen());
                        else ClientPlayNetworking.send(new PowerPayload(i));
                    }
                }
            }
        });
    }

    // The flight pose applies to your own powered player while flying
    public static boolean posing(Object state) {
        var player = Minecraft.getInstance().player;
        return status.active() && player != null && player.getAbilities().flying
                && state instanceof AvatarRenderState avatar && avatar.id == player.getId();
    }

    // Panel on the left: each power, its current key and its cooldown
    private static void drawHud(GuiGraphicsExtractor graphics, KeyMapping[] keys) {
        if (!status.active()) return;
        if (flash > 0) {
            int w = graphics.guiWidth(), h = graphics.guiHeight();
            int color = (flash * 12 << 24) | 0xFFD23F;
            graphics.fill(0, 0, w, 10, color);
            graphics.fill(0, h - 10, w, h, color);
            graphics.fill(0, 10, 10, h - 10, color);
            graphics.fill(w - 10, 10, w, h - 10, color);
        }
        String[] labels = {"Light beam", "Solar nova", status.holding() ? "THROW" : "Lift"};
        int[] left = {status.beam(), status.nova(), status.holding() ? 0 : status.lift()};
        int[] max = {20, 200, 100};
        var font = Minecraft.getInstance().font;

        graphics.fill(4, 40, 134, 100, 0x90000000);
        graphics.fill(4, 40, 134, 42, 0xFFFFD23F);
        graphics.text(font, "GOLDEN GUARDIAN", 9, 46, 0xFFFFD23F);
        for (int i = 0; i < labels.length; i++) {
            int y = 59 + i * 14;
            String key = keys[i + 1].getTranslatedKeyMessage().getString();
            String wait = left[i] > 0 ? " " + (left[i] + 19) / 20 + "s" : "";
            graphics.text(font, "[" + key + "] " + labels[i] + wait, 9, y,
                    left[i] > 0 ? 0xFF999999 : 0xFFFFFFFF);
            int width = 120 * (max[i] - left[i]) / max[i];
            graphics.fill(9, y + 10, 9 + width, y + 11, 0xFFFFD23F);
        }
    }
}
