package ua.borya.control;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.ArrowItem;
import net.minecraft.item.AxeItem;
import net.minecraft.item.BowItem;
import net.minecraft.item.CrossbowItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.entity.attribute.EntityAttribute;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.screen.slot.SlotActionType;

import java.util.function.ToDoubleFunction;

/** Робота з інвентарем бота: броня, тотем, щит, зброя, їжа. */
final class Gear {
    private Gear() {}

    private static final int OFFHAND_BUTTON = 40;

    /** індекс інвентарю (0..35) -> номер слота в екрані гравця */
    private static int slotId(int index) {
        return index < 9 ? 36 + index : index;
    }

    private static void click(MinecraftClient client, int slot, int button, SlotActionType type) {
        client.interactionManager.clickSlot(client.player.playerScreenHandler.syncId, slot, button, type, client.player);
    }

    static int best(ClientPlayerEntity self, ToDoubleFunction<ItemStack> score) {
        int found = -1;
        double top = 0;
        for (int i = 0; i < 36; i++) {
            double value = score.applyAsDouble(self.getInventory().getStack(i));
            if (value > top) {
                top = value;
                found = i;
            }
        }
        return found;
    }

    private static double attribute(ItemStack stack, RegistryEntry<EntityAttribute> wanted) {
        var component = stack.get(DataComponentTypes.ATTRIBUTE_MODIFIERS);
        if (component == null) return 0;
        double sum = 0;
        for (var entry : component.modifiers()) {
            if (entry.attribute().equals(wanted)) sum += entry.modifier().value();
        }
        return sum;
    }

    private static double armorScore(ItemStack stack, EquipmentSlot slot) {
        var equippable = stack.get(DataComponentTypes.EQUIPPABLE);
        if (equippable == null || equippable.slot() != slot) return 0;
        double armor = attribute(stack, EntityAttributes.ARMOR);
        if (armor <= 0) return 0;
        return armor * 10 + attribute(stack, EntityAttributes.ARMOR_TOUGHNESS) + (stack.hasEnchantments() ? 5 : 0);
    }

    /** Одна дія за виклик: вдягає кращу броню та кладе тотем або щит у ліву руку. */
    static void maintain(MinecraftClient client, boolean wantTotem) {
        ClientPlayerEntity self = client.player;
        if (self.currentScreenHandler != self.playerScreenHandler) return;
        if (!self.playerScreenHandler.getCursorStack().isEmpty()) return;

        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        for (int i = 0; i < slots.length; i++) {
            EquipmentSlot slot = slots[i];
            ItemStack worn = self.getEquippedStack(slot);
            if (worn.isOf(Items.ELYTRA)) continue;
            int index = best(self, stack -> armorScore(stack, slot));
            if (index < 0 || armorScore(self.getInventory().getStack(index), slot) <= armorScore(worn, slot)) continue;
            if (worn.isEmpty()) {
                click(client, slotId(index), 0, SlotActionType.QUICK_MOVE);
            } else {
                click(client, slotId(index), 0, SlotActionType.PICKUP);
                click(client, 5 + i, 0, SlotActionType.PICKUP);
                click(client, slotId(index), 0, SlotActionType.PICKUP);
            }
            return;
        }

        if (self.isUsingItem()) return;
        ItemStack off = self.getOffHandStack();
        int totem = best(self, stack -> stack.isOf(Items.TOTEM_OF_UNDYING) ? 1 : 0);
        int shield = best(self, stack -> stack.isOf(Items.SHIELD) ? 1 : 0);
        int chosen = -1;
        if (wantTotem) {
            if (!off.isOf(Items.TOTEM_OF_UNDYING)) chosen = totem;
        } else if (!off.isOf(Items.SHIELD)) {
            chosen = shield >= 0 ? shield : (off.isEmpty() ? totem : -1);
        }
        if (chosen >= 0) click(client, slotId(chosen), OFFHAND_BUTTON, SlotActionType.SWAP);
    }

    /** Бере предмет у головну руку. */
    static boolean hold(MinecraftClient client, int index) {
        ClientPlayerEntity self = client.player;
        if (index < 0) return false;
        if (index < 9) {
            self.getInventory().setSelectedSlot(index);
            return true;
        }
        if (self.currentScreenHandler != self.playerScreenHandler) return false;
        click(client, index, self.getInventory().getSelectedSlot(), SlotActionType.SWAP);
        return true;
    }

    static void holdMelee(MinecraftClient client, boolean axeFirst) {
        hold(client, best(client.player, stack -> {
            if (stack.isIn(ItemTags.SWORDS)) return (axeFirst ? 50 : 100) + attribute(stack, EntityAttributes.ATTACK_DAMAGE);
            if (stack.getItem() instanceof AxeItem) return (axeFirst ? 100 : 50) + attribute(stack, EntityAttributes.ATTACK_DAMAGE);
            return 0;
        }));
    }

    /** @return true, якщо в руці лук або арбалет, з якого можна стріляти */
    static boolean holdRanged(MinecraftClient client) {
        ClientPlayerEntity self = client.player;
        boolean arrows = self.getOffHandStack().getItem() instanceof ArrowItem
                || best(self, stack -> stack.getItem() instanceof ArrowItem ? 1 : 0) >= 0;
        int index = best(self, stack -> {
            if (stack.getItem() instanceof CrossbowItem) return CrossbowItem.isCharged(stack) ? 3 : (arrows ? 1 : 0);
            return stack.getItem() instanceof BowItem && arrows ? 2 : 0;
        });
        return hold(client, index);
    }

    static void look(ClientPlayerEntity self, net.minecraft.util.math.Vec3d point) {
        var delta = point.subtract(self.getEyePos());
        double flat = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        self.setYaw((float) Math.toDegrees(Math.atan2(-delta.x, delta.z)));
        self.setPitch((float) -Math.toDegrees(Math.atan2(delta.y, flat)));
    }

    /** Зілля лікування або регенерації; splash вибирає вибухове. */
    static int healingPotion(ClientPlayerEntity self, boolean splash) {
        return best(self, stack -> {
            if (!stack.isOf(splash ? Items.SPLASH_POTION : Items.POTION)) return 0;
            var contents = stack.get(DataComponentTypes.POTION_CONTENTS);
            if (contents == null) return 0;
            for (var effect : contents.getEffects()) {
                if (effect.getEffectType().equals(net.minecraft.entity.effect.StatusEffects.INSTANT_HEALTH)) return 2;
                if (effect.getEffectType().equals(net.minecraft.entity.effect.StatusEffects.REGENERATION)) return 1;
            }
            return 0;
        });
    }

    static int count(ClientPlayerEntity self, java.util.function.Predicate<ItemStack> wanted) {
        return best(self, stack -> wanted.test(stack) ? 1 : 0);
    }

    static int count(ClientPlayerEntity self, net.minecraft.item.Item item) {
        return best(self, stack -> stack.isOf(item) ? 1 : 0);
    }

    /** Звичайне або вибухове зілля з вказаним ефектом. */
    static int potion(ClientPlayerEntity self, net.minecraft.registry.entry.RegistryEntry<net.minecraft.entity.effect.StatusEffect> wanted,
                      boolean splash) {
        return best(self, stack -> {
            if (!stack.isOf(splash ? Items.SPLASH_POTION : Items.POTION)) return 0;
            var contents = stack.get(DataComponentTypes.POTION_CONTENTS);
            if (contents == null) return 0;
            for (var effect : contents.getEffects()) {
                if (effect.getEffectType().equals(wanted)) return 1 + effect.getAmplifier();
            }
            return 0;
        });
    }

    static boolean holdFood(MinecraftClient client, boolean hurt) {
        return hold(client, best(client.player, stack -> {
            if (stack.isOf(Items.ROTTEN_FLESH) || stack.isOf(Items.SPIDER_EYE) || stack.isOf(Items.PUFFERFISH)
                    || stack.isOf(Items.CHORUS_FRUIT) || stack.isOf(Items.POISONOUS_POTATO)) return 0;
            if (hurt && stack.isOf(Items.GOLDEN_APPLE)) return 1000;
            if (stack.isOf(Items.ENCHANTED_GOLDEN_APPLE) || stack.isOf(Items.GOLDEN_APPLE)) return 0;
            var food = stack.get(DataComponentTypes.FOOD);
            return food == null ? 0 : food.nutrition();
        }));
    }
}
