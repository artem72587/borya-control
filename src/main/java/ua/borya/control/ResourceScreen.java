package ua.borya.control;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

/** Замовлення ресурсів: один предмет або список матеріалів Litematica. */
final class ResourceScreen extends Screen {
    private static final int ROWS = 7;
    private static String item = "";
    private static String count = "64";
    private static final Map<String, Integer> list = new LinkedHashMap<>();
    private static int page;
    private static String schematic = "";
    private static final Map<String, Integer> found = new LinkedHashMap<>();

    static void have(String reply) {
        for (String entry : reply.split(";")) {
            String[] p = entry.split(" ");
            if (p.length == 2 && p[1].matches("\\d+")) found.put(p[0], Integer.parseInt(p[1]));
        }
    }

    private final Screen parent;

    ResourceScreen(Screen parent) {
        super(Text.literal("Ресурси"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int left = width / 2 - 155;
        TextFieldWidget name = field(left, 18, 150, item, "предмет: oak_planks");
        name.setChangedListener(text -> item = text);
        button("Список", left + 154, 18, 46, () -> client.setScreen(new ItemPickerScreen(this, false, id -> item = id)));
        TextFieldWidget amount = field(left + 204, 18, 40, count, "к-сть");
        amount.setChangedListener(text -> count = text);
        button("Принести", left + 248, 18, 62, () -> {
            Identifier id = Identifier.tryParse(item.strip());
            if (id == null || !Registries.ITEM.containsId(id) || !count.strip().matches("[1-9]\\d{0,3}")) {
                BoryaControlClient.lastMessage = "Вкажіть предмет і кількість";
                return;
            }
            BoryaControlClient.send("bring", id + " " + count.strip());
        });

        button(schematic.isEmpty() ? "Вибрати схему ▶" : schematic + " ▶", left, 40, 154, () -> {
            next();
            page = 0;
            clearAndInit();
        });
        button("Принести весь список", left + 156, 40, 154, () -> {
            if (list.isEmpty()) {
                BoryaControlClient.lastMessage = "Спершу візьміть список";
                return;
            }
            StringBuilder order = new StringBuilder();
            list.forEach((id, n) -> order.append(order.isEmpty() ? "" : ";").append(id).append(' ').append(n));
            BoryaControlClient.send("bring", order.toString());
        });
        button("Скільки є у бота", left + 68, 178, 86, () -> {
            if (list.isEmpty()) {
                BoryaControlClient.lastMessage = "Спершу візьміть список";
                return;
            }
            found.clear();
            StringBuilder ids = new StringBuilder();
            list.keySet().forEach(id -> ids.append(ids.isEmpty() ? "" : ";").append(id));
            BoryaControlClient.send("have", ids.toString());
        });
        button("<", left, 178, 30, () -> page = Math.max(0, page - 1));
        button(">", left + 34, 178, 30, () -> page = Math.min(Math.max(0, (list.size() - 1) / ROWS), page + 1));
        button("Назад", left + 156, 178, 154, this::close);
        button("Зібрати й зробити все", left, 196, 154, () -> {
            if (list.isEmpty()) {
                BoryaControlClient.lastMessage = "Спершу виберіть схему";
                return;
            }
            StringBuilder order = new StringBuilder();
            list.forEach((id, n) -> order.append(order.isEmpty() ? "" : ";").append(id).append(' ').append(n));
            BoryaControlClient.send("supply", MenuScreen.typed("job.travel", "warp mine").replaceFirst("^/", "")
                    + "|" + MenuScreen.typed("job.home", "home").replaceFirst("^/", "") + "|" + order);
        });
        button("Будувати тут", left + 156, 196, 76, () -> {
            if (client.player == null || schematic.isEmpty() || schematic.contains(" ")) {
                BoryaControlClient.lastMessage = "Виберіть схему з назвою без пробілів";
                return;
            }
            var pos = client.player.getBlockPos();
            Config config = BoryaControlClient.config;
            config.baseBuild = schematic + " " + pos.getX() + " " + pos.getY() + " " + pos.getZ();
            BoryaControlClient.save();
            BoryaControlClient.send("build", config.baseBuild);
        });
        button("Полагодити", left + 234, 196, 76, () -> {
            String base = BoryaControlClient.config.baseBuild;
            if (base.isEmpty()) {
                BoryaControlClient.lastMessage = "Спершу один раз натисніть «Будувати тут»";
                return;
            }
            // той самий файл у тому самому місці: Baritone ставить лише те, чого бракує
            BoryaControlClient.send("build", base);
        });
    }

    /** Наступний файл .litematic з теки schematics; матеріали рахуються одразу. */
    private void next() {
        Path dir = FabricLoader.getInstance().getGameDir().resolve("schematics");
        java.util.List<Path> files = java.util.List.of();
        if (Files.isDirectory(dir)) {
            try (Stream<Path> found = Files.list(dir)) {
                files = found.filter(f -> f.toString().toLowerCase().endsWith(".litematic")).sorted().toList();
            } catch (IOException ignored) {
                // теку не прочитати: нижче скажемо, що схем немає
            }
        }
        if (files.isEmpty()) {
            BoryaControlClient.lastMessage = "У теці schematics немає файлів .litematic";
            return;
        }
        int index = 0;
        for (int i = 0; i < files.size(); i++) {
            if (files.get(i).getFileName().toString().equals(schematic)) index = (i + 1) % files.size();
        }
        schematic = files.get(index).getFileName().toString();
        list.clear();
        found.clear();
        try {
            list.putAll(Schematic.materials(files.get(index)));
            BoryaControlClient.lastMessage = "Матеріалів: " + list.size();
        } catch (IOException | RuntimeException e) {
            BoryaControlClient.lastMessage = "Не вдалося прочитати " + schematic;
        }
    }

    private TextFieldWidget field(int x, int y, int w, String text, String hint) {
        TextFieldWidget widget = new TextFieldWidget(textRenderer, x, y, w, 16, Text.empty());
        widget.setMaxLength(100);
        widget.setText(text);
        widget.setPlaceholder(Text.literal(hint));
        return addDrawableChild(widget);
    }

    private void button(String label, int x, int y, int w, Runnable action) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> action.run())
                .dimensions(x, y, w, 16).build());
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 5, 0xFFFFFFFF);
        int left = width / 2 - 155;
        int row = 0;
        for (var entry : list.entrySet().stream().skip((long) page * ROWS).limit(ROWS).toList()) {
            ItemStack stack = new ItemStack(Registries.ITEM.get(Identifier.of(entry.getKey())));
            int y = 62 + row++ * 16;
            context.drawItem(stack, left, y);
            Integer has = found.get(entry.getKey());
            String text = stack.getName().getString() + (has == null ? " x" + entry.getValue()
                    : ": є " + has + " з " + entry.getValue());
            int color = has == null ? 0xFFFFFFFF : has >= entry.getValue() ? 0xFF55FF55 : 0xFFFF5555;
            context.drawTextWithShadow(textRenderer, text, left + 20, y + 4, color);
        }
        context.drawCenteredTextWithShadow(textRenderer, BoryaControlClient.lastMessage, width / 2, 218, 0xFFFFFF55);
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
