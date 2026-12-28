package ua.borya.control;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.minecraft.client.network.PlayerListEntry;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Пошук гравців, групи (друг, клан, ворог) і швидкі накази. */
final class PlayersScreen extends Screen {
    private static final int ROWS = 8;
    private final Screen parent;
    private TextFieldWidget search, clanChat;
    private final ButtonWidget[][] rows = new ButtonWidget[ROWS][5];
    private List<String> names = List.of();
    private int page;

    PlayersScreen(Screen parent) {
        super(Text.literal("Гравці та клани"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int left = width / 2 - 160;
        search = field(search, left, 18, 320, "", "пошук за ніком");
        search.setChangedListener(text -> {
            page = 0;
            refresh();
        });
        for (int i = 0; i < ROWS; i++) {
            int row = i;
            int y = 38 + i * 18;
            rows[i][0] = button("", left, y, 110, () -> {
            });
            rows[i][1] = button("", left + 112, y, 50, () -> {
                BoryaControlClient.config.nextGroup(at(row));
                BoryaControlClient.save();
                BoryaControlClient.send("team", "");
                refresh();
            });
            rows[i][2] = button("Напасти", left + 164, y, 56, () -> BoryaControlClient.send("attack", at(row)));
            rows[i][3] = button("Захищати", left + 222, y, 58, () -> BoryaControlClient.send("protect", at(row)));
            rows[i][4] = button("ТПА", left + 282, y, 38, () -> BoryaControlClient.send("tpa", at(row)));
        }
        Config config = BoryaControlClient.config;
        button("<", left, 188, 30, () -> {
            page = Math.max(0, page - 1);
            refresh();
        });
        button(">", left + 32, 188, 30, () -> {
            if ((page + 1) * ROWS < names.size()) page++;
            refresh();
        });
        button("Автозахист: " + (config.autoDefend ? "так" : "ні"), left + 66, 188, 126, () -> {
            config.autoDefend = !config.autoDefend;
            sync();
        });
        button("Накази з чату: " + (config.chatOrders ? "так" : "ні"), left + 194, 188, 126, () -> {
            config.chatOrders = !config.chatOrders;
            sync();
        });
        button("Приймати ТПА ботів: " + (config.autoAccept ? "так" : "ні"), left, 208, 158, () -> {
            config.autoAccept = !config.autoAccept;
            sync();
        });
        button("Назад", left + 162, 208, 158, this::close);
        clanChat = field(clanChat, left, 226, 110, config.clanChat, "позначка кланчату");
        button("Зберегти", left + 114, 226, 66, () -> {
            config.clanChat = clanChat.getText().strip();
            sync();
        });
        button("З мого рядка в кланчаті", left + 184, 226, 136, () -> {
            String mark = BoryaControlClient.ownChatMark();
            if (mark.isEmpty()) {
                BoryaControlClient.lastMessage = "Спершу напишіть щось у клановий чат";
                return;
            }
            config.clanChat = mark;
            clanChat.setText(mark);
            BoryaControlClient.lastMessage = "Кланчат: " + mark;
            sync();
        });
        refresh();
    }

    private void sync() {
        BoryaControlClient.save();
        BoryaControlClient.send("team", "");
        clearAndInit();
    }

    private String at(int row) {
        return names.get(page * ROWS + row);
    }

    /** Онлайн-гравці та всі, кому вже задано групу. */
    private void refresh() {
        Config config = BoryaControlClient.config;
        Set<String> all = new LinkedHashSet<>();
        if (client.getNetworkHandler() != null) {
            for (PlayerListEntry entry : client.getNetworkHandler().getPlayerList()) {
                all.add(entry.getProfile().name());
            }
        }
        all.addAll(config.enemies);
        all.addAll(config.teammates);
        all.addAll(config.clan);
        String query = search.getText().strip().toLowerCase();
        List<String> found = new ArrayList<>();
        for (String name : all) {
            if (name.toLowerCase().contains(query)) found.add(name);
        }
        found.sort(String.CASE_INSENSITIVE_ORDER);
        names = found;
        page = Math.min(page, Math.max(0, (names.size() - 1) / ROWS));
        for (int i = 0; i < ROWS; i++) {
            boolean present = page * ROWS + i < names.size();
            for (ButtonWidget widget : rows[i]) widget.visible = present;
            if (present) {
                rows[i][0].setMessage(Text.literal(at(i)));
                rows[i][1].setMessage(Text.literal(config.group(at(i))));
            }
        }
    }

    @Override
    public void tick() {
        if (client.world != null && client.world.getTime() % 20 == 0) refresh();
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
