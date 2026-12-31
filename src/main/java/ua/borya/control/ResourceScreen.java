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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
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

        button("Взяти список Litematica", left, 40, 154, () -> {
            load();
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
    }

    /** Читає найновіший файл, який Litematica створює кнопкою «Write to file» у списку матеріалів. */
    private void load() {
        list.clear();
        Path dir = FabricLoader.getInstance().getConfigDir().resolve("litematica");
        Path newest = null;
        if (Files.isDirectory(dir)) {
            try (Stream<Path> files = Files.walk(dir, 3)) {
                newest = files.filter(f -> f.getFileName().toString().toLowerCase().startsWith("material")
                                && f.getFileName().toString().matches("(?i).*\\.(txt|csv)"))
                        .max(Comparator.comparingLong(f -> f.toFile().lastModified())).orElse(null);
            } catch (IOException ignored) {
                // теку не прочитати: нижче скажемо, що списку немає
            }
        }
        if (newest == null) {
            BoryaControlClient.lastMessage = "Немає файлу: у Litematica відкрийте Material List і Write to file";
            return;
        }
        Map<String, String> names = new LinkedHashMap<>();
        for (Item type : Registries.ITEM) {
            names.put(new ItemStack(type).getName().getString().toLowerCase(), Registries.ITEM.getId(type).toString());
        }
        try {
            for (String line : Files.readAllLines(newest, StandardCharsets.UTF_8)) {
                boolean table = line.startsWith("|");
                String[] cells = table ? line.substring(1).split("\\|") : line.split(",");
                if (cells.length < 3) continue;
                String id = names.get(cells[0].replace("\"", "").strip().toLowerCase());
                String missing = cells[2].replace("\"", "").strip();
                if (id != null && missing.matches("[1-9]\\d{0,5}")) list.put(id, Integer.parseInt(missing));
            }
        } catch (IOException e) {
            BoryaControlClient.lastMessage = "Не вдалося прочитати " + newest.getFileName();
            return;
        }
        BoryaControlClient.lastMessage = list.isEmpty() ? "У " + newest.getFileName() + " нічого не розпізнано"
                : "Матеріалів: " + list.size() + " (" + newest.getFileName() + ")";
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
        context.drawCenteredTextWithShadow(textRenderer, BoryaControlClient.lastMessage, width / 2, 200, 0xFFFFFF55);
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
