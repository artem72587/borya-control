package ua.borya.control.army;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

public final class ArmyScreen extends Screen {
    private static int selected; // 0 = всі
    private TextFieldWidget name, block, xyz, schematic;

    public ArmyScreen() {
        super(Text.literal("10 Борь"));
    }

    @Override
    protected void init() {
        int left = width / 2 - 155;

        button("Створити 10", left, 18, 100, () -> run("borya spawn"));
        button(selected == 0 ? "Кому: всі" : "Кому: Боря " + selected, left + 105, 18, 100, () -> {
            selected = (selected + 1) % (Army.SIZE + 1);
            clearAndInit();
        });
        button("Прибрати", left + 210, 18, 100, () -> run("borya remove"));

        name = field(name, left, 40, 150, "", "нік гравця");
        button("Атакувати", left + 155, 40, 75, () -> order("attack", name));
        button("Тімейт +/-", left + 235, 40, 75, () -> {
            if (!name.getText().isBlank()) run("borya team " + name.getText().strip());
        });

        button("Слідувати", left, 62, 100, () -> order("follow " + name.getText().strip()));
        button("Захищати", left + 105, 62, 100, () -> order("protect " + name.getText().strip()));
        button("До мене", left + 210, 62, 100, () -> order("come"));

        block = field(block, left, 84, 230, "diamond_ore", "блок");
        button("Добути", left + 235, 84, 75, () -> order("mine", block));
        String[][] presets = {{"Алмази", "diamond_ore"}, {"Залізо", "iron_ore"}, {"Незерит", "ancient_debris"}};
        for (int i = 0; i < presets.length; i++) {
            String id = presets[i][1];
            button(presets[i][0], left + i * 105, 102, 100, () -> {
                block.setText(id);
                order("mine " + id);
            });
        }

        xyz = field(xyz, left, 124, 230, "", "x y z");
        button("Іти XYZ", left + 235, 124, 75, () -> order("goto", xyz));
        schematic = field(schematic, left, 144, 230, "", "назва структури");
        button("Збудувати", left + 235, 144, 75, () -> order("build", schematic));

        button("Ферма", left, 166, 100, () -> order("farm"));
        button("Тунель", left + 105, 166, 100, () -> order("tunnel"));
        button("Дослідження", left + 210, 166, 100, () -> order("explore"));
        button("Пауза", left, 184, 100, () -> order("pause"));
        button("Продовжити", left + 105, 184, 100, () -> order("resume"));
        button("Стоп", left + 210, 184, 100, () -> order("stop"));

        button("Взяти контроль", left, 206, 150,
                () -> run(selected == 0 ? "borya next" : "borya control " + selected));
        button("Повернутися в себе", left + 160, 206, 150, () -> run("borya back"));
    }

    private void button(String label, int x, int y, int w, Runnable action) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> action.run())
                .dimensions(x, y, w, 16).build());
    }

    private TextFieldWidget field(TextFieldWidget old, int x, int y, int w, String initial, String hint) {
        TextFieldWidget widget = new TextFieldWidget(textRenderer, x, y, w, 16, Text.empty());
        widget.setMaxLength(100);
        widget.setText(old == null ? initial : old.getText());
        widget.setPlaceholder(Text.literal(hint));
        return addDrawableChild(widget);
    }

    private void run(String command) {
        ArmyClient.send(client, command);
    }

    private void order(String actionAndArg) {
        run("borya do " + selected + " " + actionAndArg.strip());
    }

    private void order(String action, TextFieldWidget source) {
        if (!source.getText().isBlank()) order(action + " " + source.getText().strip());
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 5, 0xFFFFFF);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
