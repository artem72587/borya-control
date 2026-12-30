package ua.borya.control;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

/** Заняття, команди сервера та вибір, про що бот пише. */
final class ActionsScreen extends Screen {
    /** введене зберігається між відкриттями меню */
    private static String lastCraft = "";
    private static String lastCommand = "";

    private final Screen parent;
    private TextFieldWidget craft, command, sell, slots, clan;

    ActionsScreen(Screen parent) {
        super(Text.literal("Дії бота"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        Config config = BoryaControlClient.config;
        int left = width / 2 - 155;

        button("Підбирати речі", left, 18, 100, () -> BoryaControlClient.send("collect", ""));
        button("Рибалити", left + 105, 18, 100, () -> BoryaControlClient.send("fish", ""));
        button("Лутати скрині", left + 210, 18, 100, () -> BoryaControlClient.send("loot", ""));

        craft = field(craft, left, 40, 150, lastCraft, "предмет і кількість: stick 8");
        button("Список", left + 155, 40, 50, () -> client.setScreen(new ItemPickerScreen(this, false, id -> {
            craft.setText(id + " 1");
            lastCraft = craft.getText();
            clearAndInit();
        })));
        button("Скрафтити", left + 210, 40, 100, () -> {
            if (!craft.getText().isBlank()) BoryaControlClient.send("craft", craft.getText().strip());
        });

        command = field(command, left, 62, 150, lastCommand, "/команда сервера");
        button("Добути", left + 155, 62, 50, () -> client.setScreen(new ItemPickerScreen(this, true, id -> {
            String block = id.replace("minecraft:", "");
            // руда буває і в глибинному сланці
            if (block.endsWith("_ore") && !block.startsWith("deepslate_") && !block.startsWith("nether_")) {
                block += " deepslate_" + block;
            }
            BoryaControlClient.send("mine", block);
        })));
        button("Виконати", left + 210, 62, 100, () -> {
            if (!command.getText().isBlank()) BoryaControlClient.send("command", command.getText().strip());
        });
        button("/home", left, 82, 48, () -> BoryaControlClient.send("command", "home"));
        button("/spawn", left + 52, 82, 48, () -> BoryaControlClient.send("command", "spawn"));
        button(config.regionCheck ? "Перевіряти РГ: так" : "Перевіряти РГ: ні", left + 105, 82, 100, () -> {
            config.regionCheck = !config.regionCheck;
            save();
            clearAndInit();
        });

        sell = field(sell, left, 110, 150, config.sellCommand, "команда продажу");
        slots = field(slots, left + 155, 110, 155, config.sellSlots, "слоти меню: 11,15");
        button("Продати зараз", left, 130, 100, () -> {
            save();
            BoryaControlClient.send("sell", "");
        });
        button(config.autoSell ? "Автопродаж: так" : "Автопродаж: ні", left + 105, 130, 100, () -> {
            config.autoSell = !config.autoSell;
            save();
            clearAndInit();
        });

        button("Зброя: " + (config.weapon.equals("sword") ? "меч" : config.weapon.equals("axe") ? "сокира" : "авто"),
                left + 210, 82, 100, () -> {
            config.weapon = config.weapon.equals("auto") ? "sword" : config.weapon.equals("sword") ? "axe" : "auto";
            save();
            clearAndInit();
        });
        button("Тут приват", left + 210, 130, 100, BoryaControlClient::markClaim);
        button("Зняти привати", left, 150, 100, BoryaControlClient::clearClaims);
        clan = field(clan, left + 105, 82 + 68, 100, config.clanTag, "тег клану");
        button("Зберегти клан", left + 210, 150, 100, () -> {
            save();
            BoryaControlClient.lastMessage = "Клан збережено";
        });

        String[][] topics = {{"work", "Завдання"}, {"fight", "Бій"}, {"danger", "Небезпека"}, {"loot", "Здобич"}};
        for (int i = 0; i < topics.length; i++) {
            String id = topics[i][0];
            String label = topics[i][1] + (config.say.contains(id) ? ": так" : ": ні");
            button(label, left + i * 78, 180, 76, () -> {
                if (!config.say.remove(id)) config.say.add(id);
                save();
                clearAndInit();
            });
        }
        button("Назад", left + 105, 206, 100, this::close);
        button("Склад і зілля", left, 224, 100, () -> client.setScreen(new BrewScreen(this)));
        button("Гаст / човен", left + 105, 224, 100, () -> BoryaControlClient.send("ride", ""));
        button("Злізти", left + 210, 224, 100, () -> BoryaControlClient.send("dismount", ""));
        button("Ресурси / Litematica", left, 241, 150, () -> client.setScreen(new ResourceScreen(this)));
        button("Камера (H)", left + 160, 241, 150, () -> client.setScreen(new CamScreen()));
        button("Тіні та набросок", left, 206, 100, () -> client.setScreen(new MacroScreen(this)));
        button("Розклад", left + 210, 206, 100, () -> client.setScreen(new ScheduleScreen(this)));
    }

    private void save() {
        Config config = BoryaControlClient.config;
        config.sellCommand = sell.getText().strip();
        config.sellSlots = slots.getText().strip();
        config.clanTag = clan.getText().strip();
        BoryaControlClient.save();
        BoryaControlClient.send("team", "");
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

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 5, 0xFFFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer, "Про що бот пише вам у /msg:", width / 2, 169, 0xFFFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer, BoryaControlClient.lastMessage, width / 2, 197, 0xFFFFFF55);
    }

    /** Esc і «Назад» зберігають усе введене. */
    @Override
    public void close() {
        lastCraft = craft.getText();
        lastCommand = command.getText();
        save();
        client.setScreen(parent);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
