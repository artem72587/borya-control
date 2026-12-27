package ua.borya.control;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.Collections;
import java.util.List;

/** Тіні-задачі: список записаних кроків з редагуванням, і набросок для будівництва. */
final class MacroScreen extends Screen {
    private static final int ROWS = 6;
    private final Screen parent;
    private TextFieldWidget edit;
    private int page;
    private int chosen = -1;

    MacroScreen(Screen parent) {
        super(Text.literal("Тіні-задачі та набросок"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        Config config = BoryaControlClient.config;
        List<String> steps = config.macro;
        int left = width / 2 - 160;
        if (chosen >= steps.size()) chosen = -1;
        page = Math.max(0, Math.min(page, (steps.size() - 1) / ROWS));

        button(Recorder.recording ? "Зупинити запис (K)" : "Почати запис (K)", left, 18, 130, () -> {
            Recorder.toggle();
            if (Recorder.recording) client.setScreen(null);
            else clearAndInit();
        });
        button("Запустити ботам", left + 132, 18, 100, () -> BoryaControlClient.send("macro",
                (config.macroLoop ? "loop" : "once") + "\n" + String.join("\n", config.macro)));
        button(config.macroLoop ? "По колу: так" : "По колу: ні", left + 234, 18, 86, () -> {
            config.macroLoop = !config.macroLoop;
            save();
        });
        for (int i = page * ROWS; i < Math.min(steps.size(), (page + 1) * ROWS); i++) {
            int index = i;
            String text = steps.get(i).replace("minecraft:", "");
            button((i == chosen ? "> " : "") + (i + 1) + ". " + text, left, 38 + (i % ROWS) * 17, 320, () -> {
                chosen = index;
                edit.setText(config.macro.get(index));
                clearAndInit();
            });
        }
        edit = field(edit, left, 142, 320, "", "крок: wait 30 | cmd home | goto x y z");
        button("Додати", left, 160, 62, () -> {
            if (edit.getText().isBlank()) return;
            int at = chosen < 0 ? steps.size() : chosen + 1;
            steps.add(at, edit.getText().strip());
            chosen = at;
            page = at / ROWS;
            save();
        });
        button("Змінити", left + 64, 160, 62, () -> {
            if (chosen >= 0 && !edit.getText().isBlank()) steps.set(chosen, edit.getText().strip());
            save();
        });
        button("Вище", left + 128, 160, 46, () -> {
            if (chosen > 0) Collections.swap(steps, chosen, --chosen);
            save();
        });
        button("Видалити", left + 176, 160, 58, () -> {
            if (chosen >= 0) steps.remove(chosen);
            chosen = -1;
            save();
        });
        button("Очистити", left + 236, 160, 52, () -> {
            steps.clear();
            save();
        });
        button("<", left + 290, 160, 14, () -> {
            page--;
            clearAndInit();
        });
        button(">", left + 306, 160, 14, () -> {
            page++;
            clearAndInit();
        });

        button("Зберегти набросок", left, 186, 158, () -> BoryaControlClient.lastMessage = Recorder.saveBlueprint());
        button("Збудувати, куди дивлюсь", left + 162, 186, 158, () -> BoryaControlClient.lastMessage = Recorder.build());
        button("Будівельник", left, 206, 158, () -> client.setScreen(new AreaScreen(this)));
        button("Назад", left + 162, 206, 158, this::close);
    }

    private void save() {
        BoryaControlClient.save();
        clearAndInit();
    }

    private ButtonWidget button(String label, int x, int y, int w, Runnable action) {
        return addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> action.run())
                .dimensions(x, y, w, 15).build());
    }

    private TextFieldWidget field(TextFieldWidget old, int x, int y, int w, String initial, String hint) {
        TextFieldWidget widget = new TextFieldWidget(textRenderer, x, y, w, 15, Text.empty());
        widget.setMaxLength(200);
        widget.setText(old == null ? initial : old.getText());
        widget.setPlaceholder(Text.literal(hint));
        return addDrawableChild(widget);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 5, 0xFFFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer, BoryaControlClient.lastMessage, width / 2, 228, 0xFFFFFF55);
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
