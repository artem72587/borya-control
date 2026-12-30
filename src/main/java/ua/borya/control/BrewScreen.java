package ua.borya.control;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

/** Усі зілля з іконками, склад і сканування скринь. */
final class BrewScreen extends Screen {
    private static final String[] FORMS = {"drink", "splash", "lingering"};
    private static final String[] FORM_NAMES = {"пити", "вибухове", "осідаюче"};
    private static final String[] VARIANTS = {"normal", "long", "strong"};
    private static final String[] VARIANT_NAMES = {"звичайне", "довше", "сильніше"};
    private static int form;
    private static int variant;
    private static String price = "";

    private record Icon(ItemStack stack, ButtonWidget button) {}

    private final Screen parent;
    private final List<Icon> icons = new ArrayList<>();

    BrewScreen(Screen parent) {
        super(Text.literal("Склад і зілля"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        icons.clear();
        int left = width / 2 - 198;
        button("Форма: " + FORM_NAMES[form], left + 66, 18, 130, () -> {
            form = (form + 1) % FORMS.length;
            clearAndInit();
        });
        button("Дія: " + VARIANT_NAMES[variant], left + 200, 18, 130, () -> {
            variant = (variant + 1) % VARIANTS.length;
            clearAndInit();
        });
        var item = form == 0 ? Items.POTION : form == 1 ? Items.SPLASH_POTION : Items.LINGERING_POTION;
        int index = 0;
        for (var entry : Brews.ALL.entrySet()) {
            String id = entry.getKey();
            Brews.Brew brew = entry.getValue();
            var potion = variant == 1 ? brew.longer() : variant == 2 ? brew.stronger() : brew.base();
            ItemStack stack = PotionContentsComponent.createStack(item, potion == null ? brew.base() : potion);
            String name = stack.getName().getString()
                    .replaceFirst("(?i)^(splash |lingering )?potion of (the )?", "")
                    .replaceFirst("(?iu)^(вибухове |осідаюче |туманне )?зілля ", "");
            ButtonWidget widget = button("    " + name, left + (index % 3) * 132, 40 + (index / 3) * 19, 130,
                    () -> BoryaControlClient.send("brew", id + " " + FORMS[form] + " " + VARIANTS[variant]));
            widget.active = potion != null;
            icons.add(new Icon(stack, widget));
            index++;
        }
        button("Сканувати склад", left, 178, 130, () -> BoryaControlClient.send("scan", ""));
        button("Скласти лут", left + 132, 178, 130, () -> BoryaControlClient.send("store", ""));
        button("Назад", left + 264, 178, 130, this::close);
        TextFieldWidget field = new TextFieldWidget(textRenderer, left, 214, 130, 16, Text.empty());
        field.setMaxLength(9);
        field.setText(price);
        field.setPlaceholder(Text.literal("ціна"));
        field.setChangedListener(text -> price = text);
        addDrawableChild(field);
        button("Продати 1 зілля на /ah", left + 132, 214, 262, () -> BoryaControlClient.send("ahsell", price.strip()));
    }

    private ButtonWidget button(String label, int x, int y, int w, Runnable action) {
        return addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> action.run())
                .dimensions(x, y, w, 17).build());
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        for (Icon icon : icons) context.drawItem(icon.stack(), icon.button().getX() + 2, icon.button().getY());
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 6, 0xFFFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer, BoryaControlClient.lastMessage, width / 2, 202, 0xFFFFFF55);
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
