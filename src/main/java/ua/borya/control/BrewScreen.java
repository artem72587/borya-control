package ua.borya.control;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

/** Складання луту та варіння зілля. */
final class BrewScreen extends Screen {
    private final Screen parent;
    private boolean splash = true;

    BrewScreen(Screen parent) {
        super(Text.literal("Склад і зілля"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int left = width / 2 - 155;
        button("Скласти лут у скрині", left, 24, 310, () -> BoryaControlClient.send("store", ""));
        String[][] potions = {{"healing", "Лікування"}, {"strength", "Сила"}, {"speed", "Швидкість"},
                {"fire", "Вогнестійкість"}, {"regen", "Регенерація"}};
        for (int i = 0; i < potions.length; i++) {
            String id = potions[i][0];
            button("Зварити: " + potions[i][1], left + (i % 2) * 160, 60 + (i / 2) * 22, 150,
                    () -> BoryaControlClient.send("brew", id + (splash ? " splash" : " drink")));
        }
        button(splash ? "Тип: вибухове" : "Тип: пити", left + 160, 104, 150, () -> {
            splash = !splash;
            clearAndInit();
        });
        button("Назад", left + 80, 150, 150, this::close);
    }

    private void button(String label, int x, int y, int w, Runnable action) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> action.run())
                .dimensions(x, y, w, 18).build());
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 8, 0xFFFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer, BoryaControlClient.lastMessage, width / 2, 180, 0xFFFFFF55);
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
