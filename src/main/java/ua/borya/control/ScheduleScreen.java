package ua.borya.control;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

/** Розклад: кроки виконуються по колу, поки увімкнено. */
final class ScheduleScreen extends Screen {
    private static final int ROWS = 7;
    private final Screen parent;
    private TextFieldWidget step, seconds;

    ScheduleScreen(Screen parent) {
        super(Text.literal("Розклад"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int left = width / 2 - 155;
        Config config = BoryaControlClient.config;
        step = field(step, left, 18, 190, "", "дія: protect, loot, goto x y z");
        seconds = field(seconds, left + 194, 18, 46, "60", "сек");
        button("Додати", left + 244, 18, 66, () -> add(step.getText().strip()));
        button("Захищати", left, 38, 76, () -> add("protect"));
        button("Скрині", left + 78, 38, 76, () -> add("loot"));
        button("Речі", left + 156, 38, 76, () -> add("collect"));
        button("Іти сюди", left + 234, 38, 76, () -> {
            if (client.player != null) add("goto " + client.player.getBlockPos().getX() + " "
                    + client.player.getBlockPos().getY() + " " + client.player.getBlockPos().getZ());
        });
        for (int i = 0; i < Math.min(ROWS, config.schedule.size()); i++) {
            int index = i;
            button((i + 1) + ". " + config.schedule.get(i).replace("|", " - ") + " с   [прибрати]",
                    left, 60 + i * 18, 310, () -> {
                        config.schedule.remove(index);
                        BoryaControlClient.save();
                        clearAndInit();
                    });
        }
        button(BoryaControlClient.scheduleRunning ? "Зупинити" : "Запустити", left, 196, 150, () -> {
            if (BoryaControlClient.scheduleRunning) {
                BoryaControlClient.scheduleRunning = false;
                BoryaControlClient.send("stop", "");
            } else {
                BoryaControlClient.startSchedule();
            }
            clearAndInit();
        });
        button("Назад", left + 160, 196, 150, this::close);
        button("Цикл шахти (залізо й алмази)", left, 212, 310, () -> {
            BoryaControlClient.scheduleRunning = false;
            BoryaControlClient.send("macro", "once\nminecycle");
        });
    }

    private void add(String order) {
        Config config = BoryaControlClient.config;
        if (order.isEmpty()) return;
        if (config.schedule.size() >= ROWS) {
            BoryaControlClient.lastMessage = "Максимум " + ROWS + " кроків";
            return;
        }
        config.schedule.add(order + "|" + seconds.getText().strip());
        BoryaControlClient.save();
        step.setText("");
        clearAndInit();
    }

    private ButtonWidget button(String label, int x, int y, int w, Runnable action) {
        return addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> action.run())
                .dimensions(x, y, w, 16).build());
    }

    private TextFieldWidget field(TextFieldWidget old, int x, int y, int w, String initial, String hint) {
        TextFieldWidget widget = new TextFieldWidget(textRenderer, x, y, w, 16, Text.empty());
        widget.setMaxLength(100);
        widget.setText(old == null ? initial : old.getText());
        widget.setPlaceholder(Text.literal(hint));
        return addDrawableChild(widget);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 5, 0xFFFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer, BoryaControlClient.lastMessage, width / 2, 230, 0xFFFFFF55);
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
