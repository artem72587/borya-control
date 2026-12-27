package ua.borya.control;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

/** Будівельник: виділена клавішею J ділянка, боти ділять її між собою. */
final class AreaScreen extends Screen {
    private final Screen parent;
    private TextFieldWidget block, height;

    AreaScreen(Screen parent) {
        super(Text.literal("Будівельник"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int left = width / 2 - 155;
        block = field(block, left, 70, 200, "cobblestone", "чим забудувати");
        height = field(height, left + 205, 70, 105, "0", "висота");
        button("Забудувати", left, 94, 150, () -> start(false));
        button("Скопати", left + 160, 94, 150, () -> start(true));
        button("Зупинити", left, 116, 150, () -> BoryaControlClient.send("stop", ""));
        button("Назад", left + 160, 116, 150, this::close);
        button("Кут 1: куди дивлюсь", left, 140, 150, () -> Recorder.setCorner(1));
        button("Кут 2: куди дивлюсь", left + 160, 140, 150, () -> Recorder.setCorner(2));
        button("Кут 1: де стою", left, 162, 150, () -> stand(1));
        button("Кут 2: де стою", left + 160, 162, 150, () -> stand(2));
        button("Прибрати виділення", left + 80, 184, 150, () -> {
            Recorder.corner1 = null;
            Recorder.corner2 = null;
        });
    }

    private void stand(int number) {
        if (client.player == null) return;
        BlockPos pos = client.player.getBlockPos().down();
        if (number == 1) Recorder.corner1 = pos;
        else Recorder.corner2 = pos;
    }

    private void start(boolean dig) {
        BoryaControlClient.lastMessage = build(dig);
    }

    private String build(boolean dig) {
        if (Recorder.corner1 == null || Recorder.corner2 == null) return "Спершу поставте два кути клавішею J";
        BlockPos min = BlockPos.min(Recorder.corner1, Recorder.corner2);
        BlockPos max = BlockPos.max(Recorder.corner1, Recorder.corner2);
        String name = block.getText().strip();
        if (!dig && !name.matches("[a-z0-9_:]+")) return "Вкажіть блок, напр. cobblestone";
        int layers;
        try {
            layers = Math.max(0, Math.min(64, Integer.parseInt(height.getText().strip())));
        } catch (NumberFormatException e) {
            return "Висота - це число";
        }
        int bottom = min.getY(), top = max.getY();
        if (layers > 0) {
            if (dig) {
                bottom = top - layers + 1;
            } else {
                bottom = top + 1;
                top = top + layers;
            }
        }
        BoryaControlClient.dropStale();
        var names = BoryaControlClient.bots.keySet().stream()
                .filter(n -> BoryaControlClient.selected.isEmpty() || BoryaControlClient.selected.contains(n)).toList();
        if (names.isEmpty()) return "Немає ботів";
        // ріжемо на смуги вздовж довшої сторони
        boolean alongX = max.getX() - min.getX() >= max.getZ() - min.getZ();
        int from = alongX ? min.getX() : min.getZ();
        int length = (alongX ? max.getX() : max.getZ()) - from + 1;
        int workers = Math.min(names.size(), length);
        for (int i = 0; i < workers; i++) {
            int start = from + length * i / workers;
            int end = from + length * (i + 1) / workers - 1;
            String area = (alongX ? start : min.getX()) + " " + bottom + " " + (alongX ? min.getZ() : start) + " "
                    + (alongX ? end : max.getX()) + " " + top + " " + (alongX ? max.getZ() : end);
            BoryaControlClient.sendTo(names.get(i), "area", (dig ? "-" : name) + " " + area);
        }
        return (dig ? "Копають" : "Будують") + " ботів: " + workers;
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

    private static String corner(BlockPos pos) {
        return pos == null ? "не задано" : pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 8, 0xFFFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer, "Кут 1: " + corner(Recorder.corner1)
                + "   Кут 2: " + corner(Recorder.corner2) + "   (клавіша J)", width / 2, 30, 0xFFFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer, "Висота 0 - рівно між кутами", width / 2, 50, 0xFFAAAAAA);
        context.drawCenteredTextWithShadow(textRenderer, BoryaControlClient.lastMessage, width / 2, 208, 0xFFFFFF55);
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
