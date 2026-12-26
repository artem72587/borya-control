package ua.borya.control;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

/** До 20 ботів: натисніть на бота, щоб команди йшли лише йому. */
final class BotListScreen extends Screen {
    private static final int SLOTS = 20;
    private final Screen parent;
    private final ButtonWidget[] buttons = new ButtonWidget[SLOTS];
    private List<String> names = List.of();

    BotListScreen(Screen parent) {
        super(Text.literal("Боти"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int left = width / 2 - 205;
        for (int i = 0; i < SLOTS; i++) {
            int slot = i;
            buttons[i] = addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
                if (slot < names.size()) choose(names.get(slot));
            }).dimensions(left + (i / 10) * 210, 20 + (i % 10) * 18, 200, 16).build());
        }
        addDrawableChild(ButtonWidget.builder(Text.literal("Команди всім"), b -> choose(""))
                .dimensions(left, 206, 200, 16).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Назад"), b -> close())
                .dimensions(left + 210, 206, 200, 16).build());
        tick();
    }

    private void choose(String name) {
        BoryaControlClient.selected = name;
        close();
    }

    @Override
    public void tick() {
        BoryaControlClient.dropStale();
        names = new ArrayList<>(BoryaControlClient.bots.keySet());
        for (int i = 0; i < SLOTS; i++) {
            boolean present = i < names.size();
            buttons[i].visible = present;
            if (present) {
                BoryaControlClient.BotInfo bot = BoryaControlClient.bots.get(names.get(i));
                buttons[i].setMessage(Text.literal(names.get(i) + " | HP " + bot.hp() + " | " + bot.task()));
            }
        }
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 6, 0xFFFFFFFF);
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
