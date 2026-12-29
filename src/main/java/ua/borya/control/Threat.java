package ua.borya.control;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;

import java.util.List;

/** Оцінка гравців-противників за бронею та зброєю. */
final class Threat {
    private Threat() {
    }

    private static double sum(ItemStack stack, Object attribute) {
        var component = stack.get(DataComponentTypes.ATTRIBUTE_MODIFIERS);
        if (component == null) return 0;
        double total = 0;
        for (var entry : component.modifiers()) {
            if (entry.attribute().equals(attribute)) total += entry.modifier().value();
        }
        return total;
    }

    private static double damage(LivingEntity who) {
        ItemStack hand = who.getMainHandStack();
        if (hand.isOf(Items.BOW)) return 7;
        if (hand.isOf(Items.CROSSBOW)) return 8;
        double damage = 1 + sum(hand, EntityAttributes.ATTACK_DAMAGE);
        return hand.hasEnchantments() ? damage + 2.5 : damage;
    }

    private static double armor(LivingEntity who) {
        double armor = 0;
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST,
                EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack stack = who.getEquippedStack(slot);
            armor += sum(stack, EntityAttributes.ARMOR) + sum(stack, EntityAttributes.ARMOR_TOUGHNESS) / 2;
            // зачарована броня помітно міцніша
            if (stack.hasEnchantments()) armor += 1.5;
        }
        return armor;
    }

    private static double taken(double damage, double armor) {
        return damage * (1 - Math.min(20, armor) * 0.04);
    }

    /**
     * @return у скільки разів довше проживу я, ніж вони всі разом; менше 1 - вони сильніші
     */
    static double ratio(LivingEntity self, double health, List<LivingEntity> enemies) {
        double theirs = 0;
        double theirHealth = 0;
        for (LivingEntity enemy : enemies) {
            theirs += taken(damage(enemy), armor(self));
            double hit = Math.max(0.5, taken(damage(self), armor(enemy)));
            theirHealth += Math.max(1, enemy.getHealth()) / hit;
        }
        double iLive = health / Math.max(0.5, theirs);
        return iLive / Math.max(0.1, theirHealth);
    }
}
