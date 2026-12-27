package ua.borya.control;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

/** До 20 ботів: натисніть на бота, щоб команди йшли лише йому. Іконка зліва змінює клас. */
final class BotListScreen extends Screen {
    private static final int SLOTS = 20;
    private final Screen parent;
    private final ButtonWidget[] buttons = new ButtonWidget[SLOTS];
    private final ButtonWidget[] icons = new ButtonWidget[SLOTS];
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
            int x = left + (i / 10) * 210;
            int y = 20 + (i % 10) * 18;
            icons[i] = addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
                if (slot >= names.size()) return;
                Roles.next(names.get(slot));
                tick();
            }).dimensions(x, y, 18, 16).build());
            buttons[i] = addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
                if (slot >= names.size()) return;
                String name = names.get(slot);
                if (!BoryaControlClient.selected.remove(name)) BoryaControlClient.selected.add(name);
                tick();
            }).dimensions(x + 20, y, 180, 16).build());
        }
        addDrawableChild(ButtonWidget.builder(Text.literal("Команди всім"), b -> {
            BoryaControlClient.selected.clear();
            close();
        })
                .dimensions(left, 206, 200, 16).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Готово"), b -> close())
                .dimensions(left + 210, 206, 200, 16).build());
        Config config = BoryaControlClient.config;
        addDrawableChild(ButtonWidget.builder(Text.literal("Ділитися речами: " + (config.share ? "так" : "ні")), b -> {
            config.share = !config.share;
            BoryaControlClient.save();
            clearAndInit();
        }).dimensions(left, 224, 200, 14).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Список на екрані: " + (config.hud ? "так" : "ні")), b -> {
            config.hud = !config.hud;
            BoryaControlClient.save();
            clearAndInit();
        }).dimensions(left + 210, 224, 200, 14).build());
        tick();
    }

    @Override
    public void tick() {
        BoryaControlClient.dropStale();
        names = new ArrayList<>(BoryaControlClient.bots.keySet());
        for (int i = 0; i < SLOTS; i++) {
            boolean present = i < names.size();
            buttons[i].visible = present;
            icons[i].visible = present;
            if (present) {
                BoryaControlClient.BotInfo bot = BoryaControlClient.bots.get(names.get(i));
                buttons[i].setMessage(Text.literal((BoryaControlClient.selected.contains(names.get(i)) ? "✔ " : "") + names.get(i) + " | " + Roles.get(names.get(i)).title + " | HP " + bot.hp() + " | " + bot.task()));
            }
        }
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 6, 0xFFFFFFFF);
        for (int i = 0; i < Math.min(SLOTS, names.size()); i++) {
            context.drawItem(new ItemStack(Roles.get(names.get(i)).icon()), icons[i].getX() + 1, icons[i].getY());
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
