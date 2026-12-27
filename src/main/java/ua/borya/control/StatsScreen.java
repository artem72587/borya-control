package ua.borya.control;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.util.Map;

/** Скільки руди накопали боти. */
final class StatsScreen extends Screen {
    private final Screen parent;

    StatsScreen(Screen parent) {
        super(Text.literal("Здобич ботів"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int left = width / 2 - 155;
        addDrawableChild(ButtonWidget.builder(Text.literal("Скинути лічильник"), b -> BoryaControlClient.resetStats())
                .dimensions(left, 206, 150, 16).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Назад"), b -> close())
                .dimensions(left + 160, 206, 150, 16).build());
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 8, 0xFFFFFFFF);
        Map<String, int[]> stats = BoryaControlClient.config.stats;
        int[] total = new int[3];
        for (int[] values : stats.values()) {
            for (int i = 0; i < 3; i++) total[i] += values[i];
        }
        context.drawCenteredTextWithShadow(textRenderer, "Разом:  залізо " + total[0] + "   алмази " + total[1]
                + "   незерит " + total[2], width / 2, 24, 0xFF55FF55);
        int index = 0;
        for (var entry : stats.entrySet()) {
            if (index >= 20) break;
            int[] v = entry.getValue();
            String line = entry.getKey() + ": З " + v[0] + "  А " + v[1] + "  Н " + v[2];
            context.drawTextWithShadow(textRenderer, line, width / 2 - 200 + (index / 10) * 205,
                    42 + (index % 10) * 15, 0xFFFFFFFF);
            index++;
        }
    }

    @Override
    public void close() {
        client.setScreen(parent);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
