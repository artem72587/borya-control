package ua.borya.control;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Головне меню з вкладками. */
final class MenuScreen extends Screen {
    private static final String[] TABS = {"Боти", "Бій", "Робота", "Будова", "Гравці", "Налаштування"};
    private static final int TAB_WIDTH = 72;
    private final ButtonWidget[] tabs = new ButtonWidget[TABS.length];
    private static final int ROWS = 4;
    private static int tab;
    private static int page;
    /** введене зберігається між вкладками та відкриттями */
    private static final Map<String, String> typed = new HashMap<>();

    private final ButtonWidget[] players = new ButtonWidget[ROWS];
    private List<String> names = List.of();

    MenuScreen() {
        super(Text.literal("Borya Control"));
    }

    @Override
    protected void init() {
        // вкладки стовпчиком зліва, вміст праворуч
        int left = width / 2 - 116;
        for (int i = 0; i < TABS.length; i++) {
            int index = i;
            tabs[i] = button(TABS[i], left - TAB_WIDTH - 6, 40 + i * 22, TAB_WIDTH, () -> {
                // гравці та клани мають власний екран із пошуком
                if (index == 4) {
                    client.setScreen(new PlayersScreen(this));
                    return;
                }
                tab = index;
                clearAndInit();
            });
            tabs[i].active = tab != i;
        }
        players[0] = null;
        switch (tab) {
            case 0 -> home(left);
            case 1 -> fight(left);
            case 2 -> work(left);
            case 3 -> build(left);
            default -> settings(left);
        }
        button("СТОП", left, 210, 100, () -> {
            BoryaControlClient.scheduleRunning = false;
            BoryaControlClient.send("stop", "");
        });
        button("Кому: " + (BoryaControlClient.selected.isEmpty() ? "всім"
                : BoryaControlClient.selected.size() == 1 ? BoryaControlClient.selected.iterator().next()
                : "вибрано " + BoryaControlClient.selected.size()), left + 105, 210, 205,
                () -> client.setScreen(new BotListScreen(this)));
    }

    private void home(int left) {
        Config config = BoryaControlClient.config;
        button("Режим: " + config.mode, left, 40, 110, () -> {
            apply();
            config.mode = Config.Mode.values()[(config.mode.ordinal() + 1) % Config.Mode.values().length];
            BoryaControlClient.save();
            BoryaControlClient.restart();
            clearAndInit();
        });
        field("host", left + 113, 40, 100, config.host);
        field("port", left + 216, 40, 40, String.valueOf(config.port));
        button("Зв'язок", left + 259, 40, 51, () -> {
            apply();
            BoryaControlClient.restart();
        });
        String me = client.player == null ? "" : client.player.getGameProfile().name();
        grid(left, 64,
                "Слідувати за мною", (Runnable) () -> BoryaControlClient.send("follow", me),
                "Захищати мене", (Runnable) () -> BoryaControlClient.send("protect", me),
                "ТПА боти до мене", (Runnable) () -> BoryaControlClient.send("tpa", ""),
                "ТПА я до Борі", (Runnable) BoryaControlClient::teleportToBot,
                "Пауза", (Runnable) () -> BoryaControlClient.send("pause", ""),
                "Продовжити", (Runnable) () -> BoryaControlClient.send("resume", ""),
                "Боти: /home", (Runnable) () -> BoryaControlClient.send("command", "home"),
                "Боти: /spawn", (Runnable) () -> BoryaControlClient.send("command", "spawn"),
                "Взяти контроль", (Runnable) BoryaControlClient::takeControl,
                "Здобич", (Runnable) () -> client.setScreen(new StatsScreen(this)),
                "Гравці та клани", (Runnable) () -> client.setScreen(new PlayersScreen(this)),
                "Фарм грошей", (Runnable) () -> BoryaControlClient.send("job",
                        "pumpkin|256|999999|" + config.farmWarp + "|" + config.farmSell + "|sell"));
        TextFieldWidget command = field("command", left, 178, 228, "");
        command.setPlaceholder(Text.literal("/команда сервера для ботів"));
        button("Виконати", left + 232, 178, 78, () -> send("command", "command"));
    }

    private void fight(int left) {
        Config config = BoryaControlClient.config;
        TextFieldWidget name = field("name", left, 108, 150, "");
        name.setPlaceholder(Text.literal("нік гравця"));
        for (int i = 0; i < ROWS; i++) {
            int row = i;
            players[i] = button("", left, 40 + i * 16, 132, () -> {
                int index = page * ROWS + row;
                if (index < names.size()) name.setText(names.get(index));
            });
        }
        button("▲", left + 134, 40, 16, () -> page = Math.max(0, page - 1));
        button("▼", left + 134, 88, 16, () -> {
            if ((page + 1) * ROWS < names.size()) page++;
        });
        button("Атакувати", left + 158, 40, 152, () -> send("attack", "name"));
        button("Захищати", left + 158, 58, 152, () -> send("protect", "name"));
        button("Слідувати", left + 158, 76, 152, () -> send("follow", "name"));
        button("Іти до гравця", left + 158, 94, 152, () -> send("goto_player", "name"));
        button("Тімейт +/-", left + 158, 112, 152, () -> {
            String who = value("name");
            if (who.isEmpty()) return;
            config.toggleTeammate(who);
            sync();
        });
        button("Ціль під прицілом (G)", left, 136, 152, BoryaControlClient::mark);
        TextFieldWidget radius = field("radius", left + 268, 136, 42, "16");
        button("Охороняти тут, радіус", left + 158, 136, 108, () -> BoryaControlClient.zone(radius.getText()));
        button("Відступ з " + config.retreatHp + " HP", left, 156, 152, () -> {
            config.retreatHp = config.retreatHp >= 14 ? 4 : config.retreatHp + 2;
            BoryaControlClient.save();
            clearAndInit();
        });
        button("Зброя: " + (config.weapon.equals("sword") ? "меч" : config.weapon.equals("axe") ? "сокира" : "авто"),
                left + 158, 156, 152, () -> {
                    config.weapon = config.weapon.equals("auto") ? "sword"
                            : config.weapon.equals("sword") ? "axe" : "auto";
                    sync();
                    clearAndInit();
                });
        refreshPlayers();
    }

    private void work(int left) {
        // цикл добувача: телепорт, копати норму, додому, скласти, знову
        TextFieldWidget block = field("job.block", left, 40, 150, "stone");
        button("Блок", left + 153, 40, 40, () -> pick(true, "job.block"));
        field("job.quota", left + 196, 40, 50, "128").setPlaceholder(Text.literal("за раз"));
        field("job.total", left + 249, 40, 61, "640").setPlaceholder(Text.literal("всього"));
        field("job.travel", left, 58, 100, "warp mine").setPlaceholder(Text.literal("телепорт"));
        field("job.home", left + 103, 58, 90, "home").setPlaceholder(Text.literal("додому"));
        button("Добувати по колу", left + 196, 58, 114, () -> {
            String id = block.getText().strip().replace("minecraft:", "");
            if (!id.matches("[a-z_]+") || !value("job.quota").matches("[1-9]\\d{0,4}")
                    || !value("job.total").matches("[1-9]\\d{0,5}")) {
                BoryaControlClient.lastMessage = "Блок, скільки за раз і скільки всього";
                return;
            }
            BoryaControlClient.send("job", String.join("|", id, value("job.quota"), value("job.total"),
                    value("job.travel").replaceFirst("^/", ""), value("job.home").replaceFirst("^/", "")));
        });

        field("smelt", left, 82, 150, "cobblestone");
        button("Список", left + 153, 82, 40, () -> pick(false, "smelt"));
        field("smelt.count", left + 196, 82, 40, "64");
        button("Переплавити", left + 239, 82, 71, () -> order("smelt", "smelt", "smelt.count"));
        field("craft", left, 100, 150, "stone_bricks");
        button("Список", left + 153, 100, 40, () -> pick(false, "craft"));
        field("craft.count", left + 196, 100, 40, "64");
        button("Зробити", left + 239, 100, 71, () -> order("make", "craft", "craft.count"));

        grid(left, 118,
                "Добути (без кінця)", (Runnable) () -> client.setScreen(new ItemPickerScreen(this, true, id -> {
                    String mined = id.replace("minecraft:", "");
                    // руда буває і в глибинному сланці
                    if (mined.endsWith("_ore") && !mined.startsWith("deepslate_") && !mined.startsWith("nether_")) {
                        mined += " deepslate_" + mined;
                    }
                    BoryaControlClient.send("mine", mined);
                })),
                "Ферма", (Runnable) () -> BoryaControlClient.send("farm", ""),
                "Рибалити", (Runnable) () -> BoryaControlClient.send("fish", ""),
                "Підбирати речі", (Runnable) () -> BoryaControlClient.send("collect", ""),
                "Лутати скрині", (Runnable) () -> BoryaControlClient.send("loot", ""),
                "Скласти лут", (Runnable) () -> BoryaControlClient.send("store", ""),
                "Зілля", (Runnable) () -> client.setScreen(new BrewScreen(this)),
                "Ресурси", (Runnable) () -> client.setScreen(new ResourceScreen(this)),
                "Розклад", (Runnable) () -> client.setScreen(new ScheduleScreen(this)));
        button("Алмази", left, 172, 60, () -> BoryaControlClient.send("mine", "diamond_ore deepslate_diamond_ore"));
        button("Залізо", left + 62, 172, 60, () -> BoryaControlClient.send("mine", "iron_ore deepslate_iron_ore"));
        button("Незерит", left + 124, 172, 60, () -> BoryaControlClient.send("mine", "ancient_debris"));
        button("Тунель", left + 186, 172, 50, () -> BoryaControlClient.send("tunnel", ""));
        button("Дослідження", left + 238, 172, 72, () -> BoryaControlClient.send("explore", ""));
    }

    private void build(int left) {
        Config config = BoryaControlClient.config;
        field("schematic", left, 40, 200, "").setPlaceholder(Text.literal("назва схеми"));
        button("За назвою", left + 259, 40, 51, () -> send("build", "schematic"));
        button("Тут", left + 204, 40, 53, () -> {
            String file = value("schematic");
            if (file.isEmpty() || file.contains(" ") || client.player == null) {
                BoryaControlClient.lastMessage = "Впишіть назву схеми без пробілів";
                return;
            }
            var pos = client.player.getBlockPos();
            BoryaControlClient.send("build", file + " " + pos.getX() + " " + pos.getY() + " " + pos.getZ());
        });
        grid(left, 64,
                "Схема: матеріали", (Runnable) () -> client.setScreen(new ResourceScreen(this)),
                "Забудувати / скопати", (Runnable) () -> client.setScreen(new AreaScreen(this)),
                "Тіні та набросок", (Runnable) () -> client.setScreen(new MacroScreen(this)),
                "Камера: зони (H)", (Runnable) () -> client.setScreen(new CamScreen()),
                "Тут приват", (Runnable) BoryaControlClient::markClaim,
                "Зняти привати", (Runnable) BoryaControlClient::clearClaims,
                config.regionCheck ? "Перевіряти РГ: так" : "Перевіряти РГ: ні", (Runnable) () -> {
                    config.regionCheck = !config.regionCheck;
                    sync();
                    clearAndInit();
                },
                "Гаст / човен", (Runnable) () -> BoryaControlClient.send("ride", ""),
                "Злізти", (Runnable) () -> BoryaControlClient.send("dismount", ""));
        field("xyz", left, 140, 200, "").setPlaceholder(Text.literal("x y z"));
        button("Іти XYZ", left + 204, 140, 106, () -> send("goto", "xyz"));
    }

    private void settings(int left) {
        Config config = BoryaControlClient.config;
        String[][] topics = {{"work", "Завдання"}, {"fight", "Бій"}, {"danger", "Небезпека"}, {"loot", "Здобич"}};
        for (int i = 0; i < topics.length; i++) {
            String id = topics[i][0];
            button(topics[i][1] + (config.say.contains(id) ? ": так" : ": ні"), left + i * 78, 52, 76, () -> {
                if (!config.say.remove(id)) config.say.add(id);
                sync();
                clearAndInit();
            });
        }
        field("clan", left, 74, 200, config.clanTag).setPlaceholder(Text.literal("тег клану"));
        button("Зберегти клан", left + 204, 74, 106, () -> {
            config.clanTag = value("clan");
            sync();
        });
        field("sell", left, 100, 153, config.sellCommand).setPlaceholder(Text.literal("команда меню продажу"));
        field("slots", left + 157, 100, 153, config.sellSlots).setPlaceholder(Text.literal("слоти меню: 11,15"));
        button("Продати зараз", left, 118, 153, () -> {
            saveSell();
            BoryaControlClient.send("sell", "");
        });
        button(config.autoSell ? "Автопродаж риби: так" : "Автопродаж риби: ні", left + 157, 118, 153, () -> {
            config.autoSell = !config.autoSell;
            saveSell();
            clearAndInit();
        });
        field("home", left, 170, 100, config.homeCommand).setPlaceholder(Text.literal("home"));
        button(config.autoHome ? "Сам тікає /home: так" : "Сам тікає /home: ні", left + 103, 170, 130, () -> {
            saveHome();
            config.autoHome = !config.autoHome;
            sync();
            clearAndInit();
        });
        button("/sethome", left + 236, 170, 74, () -> {
            saveHome();
            sync();
            // ставить дім там, де зараз стоїть вибраний бот
            BoryaControlClient.send("command", config.homeCommand.replaceFirst("^home", "sethome"));
        });
        field("raw", left, 146, 228, "").setPlaceholder(Text.literal("#команда Baritone"));
        button("Надіслати", left + 232, 146, 78, () -> send("raw", "raw"));
    }

    private void saveHome() {
        String home = value("home").replaceFirst("^/", "");
        if (!home.isEmpty()) BoryaControlClient.config.homeCommand = home;
    }

    private void saveSell() {
        BoryaControlClient.config.sellCommand = value("sell");
        BoryaControlClient.config.sellSlots = value("slots");
        sync();
    }

    private void sync() {
        BoryaControlClient.save();
        BoryaControlClient.send("team", "");
    }

    private void apply() {
        Config config = BoryaControlClient.config;
        if (!value("host").isEmpty()) config.host = value("host");
        try {
            int number = Integer.parseInt(value("port"));
            if (number >= 1 && number <= 65535) config.port = number;
        } catch (NumberFormatException ignored) {
            // лишаємо старий порт
        }
        BoryaControlClient.save();
    }

    /** Три кнопки в рядок: пари "напис, дія". */
    private void grid(int left, int top, Object... items) {
        for (int i = 0; i * 2 < items.length; i++) {
            button((String) items[i * 2], left + i % 3 * 104, top + i / 3 * 18, 102, (Runnable) items[i * 2 + 1]);
        }
    }

    private void pick(boolean blocks, String key) {
        client.setScreen(new ItemPickerScreen(this, blocks, id -> typed.put(key, id.replace("minecraft:", ""))));
    }

    static String typed(String key, String fallback) {
        String text = value(key);
        return text.isEmpty() ? fallback : text;
    }

    private static String value(String key) {
        return typed.getOrDefault(key, "").strip();
    }

    private void send(String type, String key) {
        if (value(key).isEmpty()) {
            BoryaControlClient.lastMessage = "Поле порожнє";
            return;
        }
        BoryaControlClient.send(type, value(key));
    }

    private void order(String type, String item, String count) {
        if (value(item).isEmpty() || !value(count).matches("[1-9]\\d{0,4}")) {
            BoryaControlClient.lastMessage = "Вкажіть предмет і кількість";
            return;
        }
        BoryaControlClient.send(type, value(item) + " " + value(count));
    }

    private ButtonWidget button(String label, int x, int y, int w, Runnable action) {
        return addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> action.run())
                .dimensions(x, y, w, 16).build());
    }

    private TextFieldWidget field(String key, int x, int y, int w, String initial) {
        TextFieldWidget widget = new TextFieldWidget(textRenderer, x, y, w, 16, Text.empty());
        widget.setMaxLength(256);
        widget.setText(typed.computeIfAbsent(key, k -> initial));
        widget.setChangedListener(text -> typed.put(key, text));
        return addDrawableChild(widget);
    }

    private void refreshPlayers() {
        if (tab != 1 || players[0] == null) return;
        List<String> online = new ArrayList<>();
        if (client.getNetworkHandler() != null) {
            for (PlayerListEntry entry : client.getNetworkHandler().getPlayerList()) {
                online.add(entry.getProfile().name());
            }
        }
        online.sort(String.CASE_INSENSITIVE_ORDER);
        names = online;
        page = Math.min(page, Math.max(0, (names.size() - 1) / ROWS));
        for (int i = 0; i < ROWS; i++) {
            int index = page * ROWS + i;
            players[i].visible = index < names.size();
            if (players[i].visible) {
                String who = names.get(index);
                players[i].setMessage(Text.literal((BoryaControlClient.config.isTeammate(who) ? "★ " : "") + who));
            }
        }
    }

    @Override
    public void tick() {
        refreshPlayers();
    }

    private String status() {
        Config config = BoryaControlClient.config;
        Link link = BoryaControlClient.link;
        if (config.mode == Config.Mode.OFF || link == null) return "Вимкнено";
        if (link.peerCount() == 0) {
            if (!link.error().isEmpty()) return "Немає зв'язку: " + link.error();
            return config.mode == Config.Mode.CONTROLLER ? "Чекаю на бота..." : "Підключаюся...";
        }
        if (config.mode == Config.Mode.BOT) return "Підключено до CONTROLLER";
        BoryaControlClient.dropStale();
        return "Ботів онлайн: " + BoryaControlClient.bots.size();
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        // вкладка під мишкою більшає
        for (ButtonWidget button : tabs) {
            boolean over = button.active && mouseX >= button.getRight() - TAB_WIDTH && mouseX < button.getRight()
                    && mouseY >= button.getY() && mouseY < button.getY() + button.getHeight();
            int wanted = over ? TAB_WIDTH + 10 : TAB_WIDTH;
            button.setX(button.getRight() - wanted);
            button.setWidth(wanted);
        }
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, status(), width / 2, 4, 0xFF55FF55);
        context.drawCenteredTextWithShadow(textRenderer, BoryaControlClient.lastMessage, width / 2, 198, 0xFFFFFF55);
        if (tab == 5) {
            context.drawCenteredTextWithShadow(textRenderer, "Про що бот пише вам у /msg:", width / 2, 40, 0xFFFFFFFF);
        }
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
