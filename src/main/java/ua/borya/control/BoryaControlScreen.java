package ua.borya.control;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

public final class BoryaControlScreen extends Screen {
    private static final int ROWS = 4;

    private final ButtonWidget[] playerButtons = new ButtonWidget[ROWS];
    private List<String> players = List.of();
    private int page;
    private TextFieldWidget host, port, name, block, xyz, schematic, command, radius;

    public BoryaControlScreen() {
        super(Text.literal("Borya Control"));
    }

    @Override
    protected void init() {
        Config config = BoryaControlClient.config;
        int left = width / 2 - 205;
        int right = width / 2 + 5;

        button("Режим: " + config.mode, left, 16, 130, () -> {
            apply();
            config.mode = Config.Mode.values()[(config.mode.ordinal() + 1) % Config.Mode.values().length];
            BoryaControlClient.save();
            BoryaControlClient.restart();
            clearAndInit();
        });
        host = field(host, left + 134, 16, 140, config.host);
        port = field(port, left + 278, 16, 50, String.valueOf(config.port));
        button("Підключити", left + 332, 16, 78, () -> {
            apply();
            BoryaControlClient.restart();
        });

        button("Боти та вибір", left, 33, 99, () -> client.setScreen(new BotListScreen(this)));
        button("Дії бота", left + 101, 33, 99, () -> client.setScreen(new ActionsScreen(this)));
        button("Гравці та клани", right, 33, 99, () -> client.setScreen(new PlayersScreen(this)));
        button("Взяти контроль", right + 101, 33, 99, BoryaControlClient::takeControl);
        button("ТПА боти", right + 134, 176, 66, () -> BoryaControlClient.send("tpa", ""));

        addDrawableChild(ButtonWidget.builder(Text.literal("Здобич"),
                b -> client.setScreen(new StatsScreen(this))).dimensions(left, 1, 90, 14).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("ТПА до Борі"),
                b -> BoryaControlClient.teleportToBot()).dimensions(width / 2 + 115, 1, 90, 14).build());

        // Ліва колонка: гравці
        for (int i = 0; i < ROWS; i++) {
            int row = i;
            playerButtons[i] = button("", left, 50 + i * 16, 180, () -> {
                int index = page * ROWS + row;
                if (index < players.size()) name.setText(players.get(index));
            });
        }
        button("▲", left + 182, 50, 18, () -> page = Math.max(0, page - 1));
        button("▼", left + 182, 98, 18, () -> {
            if ((page + 1) * ROWS < players.size()) page++;
        });
        name = field(name, left, 116, 200, "");
        name.setPlaceholder(Text.literal("нік гравця"));
        button("Атакувати", left, 134, 99, () -> player("attack"));
        button("Захищати", left + 101, 134, 99, () -> BoryaControlClient.send("protect", name.getText().strip()));
        button("Тімейт +/-", left, 152, 99, () -> {
            String who = name.getText().strip();
            if (who.isEmpty()) return;
            config.toggleTeammate(who);
            BoryaControlClient.save();
            BoryaControlClient.send("team", "");
        });
        button("Слідувати", left + 101, 152, 99, () -> player("follow"));
        button("Іти до гравця", left, 170, 99, () -> player("goto_player"));
        // схема з поля «назва схеми» будується там, де стоїте ви
        button("Будувати тут", left + 101, 170, 99, this::buildHere);

        // Права колонка: Baritone
        block = field(block, right, 50, 130, "diamond_ore");
        button("Добути", right + 134, 50, 66, () -> withText("mine", block));
        String[] presets = {"diamond_ore", "iron_ore", "ancient_debris"};
        String[] labels = {"Алмази", "Залізо", "Незерит"};
        for (int i = 0; i < presets.length; i++) {
            String preset = presets[i];
            button(labels[i], right + i * 67, 68, 66, () -> {
                block.setText(preset);
                BoryaControlClient.send("mine", preset);
            });
        }
        xyz = field(xyz, right, 86, 130, "");
        xyz.setPlaceholder(Text.literal("x y z"));
        button("Іти XYZ", right + 134, 86, 66, () -> withText("goto", xyz));
        schematic = field(schematic, right, 104, 130, "");
        schematic.setPlaceholder(Text.literal("назва схеми"));
        button("Збудувати", right + 134, 104, 66, () -> withText("build", schematic));
        button("Ферма", right, 122, 66, () -> BoryaControlClient.send("farm", ""));
        button("Тунель", right + 67, 122, 66, () -> BoryaControlClient.send("tunnel", ""));
        button("Дослідження", right + 134, 122, 66, () -> BoryaControlClient.send("explore", ""));
        button("Пауза", right, 140, 66, () -> BoryaControlClient.send("pause", ""));
        button("Продовжити", right + 67, 140, 66, () -> BoryaControlClient.send("resume", ""));
        button("Стоп", right + 134, 140, 66, () -> {
            BoryaControlClient.scheduleRunning = false;
            BoryaControlClient.send("stop", "");
        });

        button("Ціль (G)", right, 158, 66, BoryaControlClient::mark);
        button("Зона тут", right + 67, 158, 66, () -> BoryaControlClient.zone(radius.getText()));
        radius = field(radius, right + 134, 158, 66, "16");
        button("Відступ з " + config.retreatHp + " HP", right, 176, 130, () -> {
            config.retreatHp = config.retreatHp >= 14 ? 4 : config.retreatHp + 2;
            BoryaControlClient.save();
            clearAndInit();
        });

        command = field(command, left, 194, 330, "");
        command.setPlaceholder(Text.literal("#команда Baritone"));
        button("Надіслати", left + 334, 194, 76, () -> withText("raw", command));

        refreshPlayers();
    }

    private ButtonWidget button(String label, int x, int y, int w, Runnable action) {
        return addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> action.run())
                .dimensions(x, y, w, 15).build());
    }

    private TextFieldWidget field(TextFieldWidget old, int x, int y, int w, String initial) {
        TextFieldWidget widget = new TextFieldWidget(textRenderer, x, y, w, 15, Text.empty());
        widget.setMaxLength(256);
        widget.setText(old == null ? initial : old.getText());
        return addDrawableChild(widget);
    }

    private void apply() {
        Config config = BoryaControlClient.config;
        if (!host.getText().isBlank()) config.host = host.getText().strip();
        try {
            int value = Integer.parseInt(port.getText().strip());
            if (value >= 1 && value <= 65535) config.port = value;
        } catch (NumberFormatException ignored) {
            port.setText(String.valueOf(config.port));
        }
        BoryaControlClient.save();
    }

    private void buildHere() {
        String file = schematic.getText().strip();
        if (file.isEmpty() || file.contains(" ")) {
            BoryaControlClient.lastMessage = "Впишіть назву схеми без пробілів";
            return;
        }
        if (client.player == null) return;
        var pos = client.player.getBlockPos();
        BoryaControlClient.send("build", file + " " + pos.getX() + " " + pos.getY() + " " + pos.getZ());
    }

    private void player(String type) {
        withText(type, name);
    }

    private void withText(String type, TextFieldWidget source) {
        String value = source.getText().strip();
        if (value.isEmpty()) {
            BoryaControlClient.lastMessage = "Поле порожнє";
            return;
        }
        BoryaControlClient.send(type, value);
    }

    private void refreshPlayers() {
        List<String> names = new ArrayList<>();
        if (client != null && client.getNetworkHandler() != null) {
            for (PlayerListEntry entry : client.getNetworkHandler().getPlayerList()) {
                names.add(entry.getProfile().name());
            }
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        players = names;
        page = Math.min(page, Math.max(0, (players.size() - 1) / ROWS));
        for (int i = 0; i < ROWS; i++) {
            int index = page * ROWS + i;
            boolean present = index < players.size();
            playerButtons[i].visible = present;
            if (present) {
                String who = players.get(index);
                String mark = BoryaControlClient.config.isTeammate(who) ? "★ " : "";
                playerButtons[i].setMessage(Text.literal(mark + who));
            }
        }
    }

    @Override
    public void tick() {
        refreshPlayers();
    }

    private String connectionStatus() {
        Config config = BoryaControlClient.config;
        Link link = BoryaControlClient.link;
        if (config.mode == Config.Mode.OFF || link == null) return "Вимкнено";
        if (link.peerCount() == 0) {
            if (!link.error().isEmpty()) return "Немає зв'язку: " + link.error();
            return config.mode == Config.Mode.CONTROLLER ? "Чекаю на бота..." : "Підключаюся...";
        }
        if (config.mode == Config.Mode.BOT) return "Підключено до CONTROLLER";
        BoryaControlClient.dropStale();
        int online = BoryaControlClient.bots.size();
        if (BoryaControlClient.selected.isEmpty()) return "Ботів онлайн: " + online + " | команди всім";
        if (BoryaControlClient.selected.size() > 1) {
            return "Ботів онлайн: " + online + " | вибрано " + BoryaControlClient.selected.size();
        }
        String who = BoryaControlClient.selected.iterator().next();
        BoryaControlClient.BotInfo bot = BoryaControlClient.bots.get(who);
        return bot == null ? who + " не відповідає" : who + " | HP " + bot.hp() + " | " + bot.task();
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 4, 0xFFFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer, connectionStatus(), width / 2, 226, 0xFF55FF55);
        context.drawCenteredTextWithShadow(textRenderer, BoryaControlClient.lastMessage, width / 2, 212, 0xFFFFFF55);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
