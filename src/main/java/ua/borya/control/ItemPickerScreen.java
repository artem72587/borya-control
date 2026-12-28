package ua.borya.control;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Вибір предмета значком із пошуком, як у JEI. */
final class ItemPickerScreen extends Screen {
    private static final int COLUMNS = 12;
    private static final int ROWS = 7;
    private static final int CELL = 20;

    private final Screen parent;
    private final boolean blocksOnly;
    private final Consumer<String> chosen;
    private final List<Item> found = new ArrayList<>();
    private final List<ButtonWidget> cells = new ArrayList<>();
    private TextFieldWidget search;
    private String query = "";
    private int page;

    ItemPickerScreen(Screen parent, boolean blocksOnly, Consumer<String> chosen) {
        super(Text.literal(blocksOnly ? "Що добути" : "Що скрафтити"));
        this.parent = parent;
        this.blocksOnly = blocksOnly;
        this.chosen = chosen;
    }

    @Override
    protected void init() {
        int left = width / 2 - COLUMNS * CELL / 2;
        cells.clear();
        search = new TextFieldWidget(textRenderer, left, 18, COLUMNS * CELL, 16, Text.empty());
        search.setPlaceholder(Text.literal("пошук: назва або id"));
        search.setText(query);
        search.setChangedListener(text -> {
            query = text;
            page = 0;
            filter();
        });
        addDrawableChild(search);
        setInitialFocus(search);
        for (int i = 0; i < COLUMNS * ROWS; i++) {
            int index = i;
            cells.add(addDrawableChild(ButtonWidget.builder(Text.empty(), b -> pick(index))
                    .dimensions(left + i % COLUMNS * CELL, 40 + i / COLUMNS * CELL, CELL, CELL).build()));
        }
        int bottom = 44 + ROWS * CELL;
        addDrawableChild(ButtonWidget.builder(Text.literal("<"), b -> turn(-1)).dimensions(left, bottom, 40, 16).build());
        addDrawableChild(ButtonWidget.builder(Text.literal(">"), b -> turn(1)).dimensions(left + 45, bottom, 40, 16).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Назад"), b -> close())
                .dimensions(left + COLUMNS * CELL - 80, bottom, 80, 16).build());
        filter();
    }

    private void filter() {
        String wanted = query.strip().toLowerCase();
        found.clear();
        for (Item item : Registries.ITEM) {
            if (item == Items.AIR || blocksOnly && !(item instanceof BlockItem)) continue;
            if (Registries.ITEM.getId(item).toString().contains(wanted)
                    || new ItemStack(item).getName().getString().toLowerCase().contains(wanted)) {
                found.add(item);
            }
        }
        refresh();
    }

    private void turn(int by) {
        int pages = Math.max(1, (found.size() + cells.size() - 1) / (COLUMNS * ROWS));
        page = Math.floorMod(page + by, pages);
        refresh();
    }

    private void refresh() {
        for (int i = 0; i < cells.size(); i++) {
            cells.get(i).visible = page * COLUMNS * ROWS + i < found.size();
        }
    }

    private void pick(int cell) {
        int index = page * COLUMNS * ROWS + cell;
        if (index >= found.size()) return;
        client.setScreen(parent);
        chosen.accept(Registries.ITEM.getId(found.get(index)).toString());
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 5, 0xFFFFFFFF);
        for (int i = 0; i < cells.size(); i++) {
            int index = page * COLUMNS * ROWS + i;
            if (index >= found.size()) break;
            ButtonWidget cell = cells.get(i);
            ItemStack stack = new ItemStack(found.get(index));
            context.drawItem(stack, cell.getX() + 2, cell.getY() + 2);
            if (cell.isHovered()) {
                context.drawCenteredTextWithShadow(textRenderer, stack.getName(), width / 2, 64 + ROWS * CELL, 0xFFFFFF55);
            }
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
