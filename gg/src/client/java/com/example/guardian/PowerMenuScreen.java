package com.example.guardian;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

// Hover a slice of the wheel to read about that power. Esc closes it.
public class PowerMenuScreen extends Screen {
    // Order: top, right, bottom, left
    private static final String[] NAMES = {"Flight", "Light beam", "Solar nova", "Telekinesis"};
    private static final String[][] TEXT = {
        {"G turns your powers on. Double-tap jump to fly.", "You also get strength, speed and healing."},
        {"R fires a beam that follows your aim.", "It damages creatures up to 40 blocks away."},
        {"V releases a sunburst that damages", "and knocks back nearby hostile mobs."},
        {"B lifts up to six creatures you look toward.", "Press B again to throw them."}
    };

    public PowerMenuScreen() {
        super(Component.literal("Powers"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        int cx = width / 2, cy = height / 2 - 20;
        int hover = slice(mouseX - cx, mouseY - cy);

        for (int x = -80; x < 80; x += 2) {
            for (int y = -80; y < 80; y += 2) {
                int slice = slice(x + 1, y + 1);
                if (slice < 0) continue;
                graphics.fill(cx + x, cy + y, cx + x + 2, cy + y + 2,
                        slice == hover ? 0xE0FFD23F : (slice % 2 == 0 ? 0xC0202020 : 0xC0333333));
            }
        }

        int[][] at = {{0, -55}, {52, 0}, {0, 55}, {-52, 0}};
        for (int i = 0; i < 4; i++) {
            centered(graphics, NAMES[i], cx + at[i][0], cy + at[i][1] - 4, 0xFFFFFFFF);
        }
        if (hover < 0) {
            centered(graphics, "Hover over a power", cx, cy + 92, 0xFFFFD23F);
            return;
        }
        centered(graphics, NAMES[hover], cx, cy + 88, 0xFFFFD23F);
        for (int i = 0; i < TEXT[hover].length; i++) {
            centered(graphics, TEXT[hover][i], cx, cy + 101 + i * 11, 0xFFFFFFFF);
        }
    }

    private static int slice(int x, int y) {
        int d = x * x + y * y;
        if (d < 22 * 22 || d > 80 * 80) return -1;
        if (Math.abs(x) > Math.abs(y)) return x > 0 ? 1 : 3;
        return y > 0 ? 2 : 0;
    }

    private void centered(GuiGraphicsExtractor graphics, String text, int x, int y, int color) {
        graphics.text(font, text, x - font.width(text) / 2, y, color);
    }
}
