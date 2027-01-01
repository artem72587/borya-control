package ua.borya.control;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ArrowItem;
import net.minecraft.item.BowItem;
import net.minecraft.item.CrossbowItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.screen.slot.SlotActionType;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** Чого боту бракує, що в нього зайве і як це віддати. */
final class Share {
    private Share() {}

    /** назва, нижче якого числа просить, скільки лишає собі, скільки віддає за раз */
    private record Kind(String name, Predicate<ItemStack> match, int low, int keep, int give) {}

    private static final List<Kind> KINDS = List.of(
            new Kind("food", Share::food, 6, 12, 8),
            new Kind("totem", s -> s.isOf(Items.TOTEM_OF_UNDYING), 1, 1, 1),
            new Kind("gapple", s -> s.isOf(Items.GOLDEN_APPLE), 1, 3, 2),
            new Kind("heal", potion(StatusEffects.INSTANT_HEALTH), 1, 4, 2),
            new Kind("strength", potion(StatusEffects.STRENGTH), 1, 2, 1),
            new Kind("speed", potion(StatusEffects.SPEED), 1, 2, 1),
            new Kind("arrow", s -> s.getItem() instanceof ArrowItem, 8, 32, 16),
            new Kind("sword", s -> s.isIn(ItemTags.SWORDS), 1, 1, 1),
            new Kind("shield", s -> s.isOf(Items.SHIELD), 1, 1, 1),
            armor("head", EquipmentSlot.HEAD), armor("chest", EquipmentSlot.CHEST),
            armor("legs", EquipmentSlot.LEGS), armor("feet", EquipmentSlot.FEET));

    private static Predicate<ItemStack> potion(RegistryEntry<StatusEffect> wanted) {
        return s -> {
            if (!s.isOf(Items.POTION) && !s.isOf(Items.SPLASH_POTION)) return false;
            var contents = s.get(DataComponentTypes.POTION_CONTENTS);
            if (contents == null) return false;
            for (var effect : contents.getEffects()) {
                if (effect.getEffectType().equals(wanted)) return true;
            }
            return false;
        };
    }

    private static Kind armor(String name, EquipmentSlot slot) {
        return new Kind(name, s -> {
            var equippable = s.get(DataComponentTypes.EQUIPPABLE);
            return equippable != null && equippable.slot() == slot && !s.isOf(Items.ELYTRA)
                    && !s.isOf(Items.CARVED_PUMPKIN) && s.get(DataComponentTypes.ATTRIBUTE_MODIFIERS) != null;
        }, 1, 0, 1);
    }

    private static boolean food(ItemStack stack) {
        return stack.get(DataComponentTypes.FOOD) != null && !stack.isOf(Items.ROTTEN_FLESH)
                && !stack.isOf(Items.SPIDER_EYE) && !stack.isOf(Items.PUFFERFISH) && !stack.isOf(Items.CHORUS_FRUIT)
                && !stack.isOf(Items.POISONOUS_POTATO) && !stack.isOf(Items.GOLDEN_APPLE)
                && !stack.isOf(Items.ENCHANTED_GOLDEN_APPLE);
    }

    private static int inventory(ClientPlayerEntity self, Kind kind) {
        int count = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack stack = self.getInventory().getStack(i);
            if (kind.match().test(stack)) count += stack.getCount();
        }
        return count;
    }

    private static boolean isArmor(Kind kind) {
        return kind.keep() == 0;
    }

    private static ItemStack worn(ClientPlayerEntity self, Kind kind) {
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
                EquipmentSlot.FEET}) {
            if (kind.name().equalsIgnoreCase(slot.getName())) return self.getEquippedStack(slot);
        }
        return ItemStack.EMPTY;
    }

    private static int total(ClientPlayerEntity self, Kind kind) {
        ItemStack other = isArmor(kind) ? worn(self, kind) : self.getOffHandStack();
        return inventory(self, kind) + (kind.match().test(other) ? other.getCount() : 0);
    }

    static List<String> needs(ClientPlayerEntity self) {
        List<String> result = new ArrayList<>();
        boolean ranged = false;
        for (int i = 0; i < 36; i++) {
            var item = self.getInventory().getStack(i).getItem();
            ranged |= item instanceof BowItem || item instanceof CrossbowItem;
        }
        for (Kind kind : KINDS) {
            if (kind.name().equals("arrow") && !ranged) continue;
            if (total(self, kind) < kind.low()) result.add(kind.name());
        }
        return result;
    }

    static List<String> spare(ClientPlayerEntity self) {
        List<String> result = new ArrayList<>();
        for (Kind kind : KINDS) {
            // броню віддаємо лише ту, що лежить в інвентарі, коли своя вже вдягнена
            boolean extra = isArmor(kind) ? inventory(self, kind) > 0 && !worn(self, kind).isEmpty()
                    : total(self, kind) > kind.keep() && inventory(self, kind) > 0;
            if (extra) result.add(kind.name());
        }
        return result;
    }

    /** Викидає зайве з інвентарю туди, куди дивиться бот. */
    static void drop(MinecraftClient client, String name) {
        ClientPlayerEntity self = client.player;
        if (!spare(self).contains(name)) return;
        for (Kind kind : KINDS) {
            if (!kind.name().equals(name)) continue;
            int left = isArmor(kind) ? 1 : Math.min(kind.give(), total(self, kind) - kind.keep());
            for (int i = 35; i >= 0 && left > 0; i--) {
                ItemStack stack = self.getInventory().getStack(i);
                if (!kind.match().test(stack)) continue;
                int slot = i < 9 ? 36 + i : i;
                int count = Math.min(left, stack.getCount());
                // кидаємо по одному, щоб не віддати весь стак
                for (int n = 0; n < count; n++) {
                    client.interactionManager.clickSlot(self.playerScreenHandler.syncId, slot, 0,
                            SlotActionType.THROW, self);
                }
                left -= count;
            }
        }
    }
}
