package ua.borya.control;

import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.potion.Potion;
import net.minecraft.potion.Potions;
import net.minecraft.registry.entry.RegistryEntry;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Рецепти всіх зілля: ланцюжок кроків від пляшки з водою. */
final class Brews {
    private Brews() {}

    record Step(RegistryEntry<Potion> from, Item ingredient, RegistryEntry<Potion> to) {}

    record Brew(RegistryEntry<Potion> base, List<Step> steps, RegistryEntry<Potion> longer,
                RegistryEntry<Potion> stronger) {}

    static final Map<String, Brew> ALL = new LinkedHashMap<>();

    private static List<Step> awkward(Item ingredient, RegistryEntry<Potion> result) {
        return List.of(new Step(Potions.WATER, Items.NETHER_WART, Potions.AWKWARD),
                new Step(Potions.AWKWARD, ingredient, result));
    }

    private static void add(String id, RegistryEntry<Potion> base, List<Step> steps, RegistryEntry<Potion> longer,
                            RegistryEntry<Potion> stronger) {
        ALL.put(id, new Brew(base, steps, longer, stronger));
    }

    /** Те саме зілля, «зіпсоване» ферментованим павучим оком. */
    private static List<Step> corrupted(String source, RegistryEntry<Potion> result) {
        Brew brew = ALL.get(source);
        List<Step> steps = new ArrayList<>(brew.steps());
        steps.add(new Step(brew.base(), Items.FERMENTED_SPIDER_EYE, result));
        return steps;
    }

    static {
        add("healing", Potions.HEALING, awkward(Items.GLISTERING_MELON_SLICE, Potions.HEALING), null, Potions.STRONG_HEALING);
        add("regen", Potions.REGENERATION, awkward(Items.GHAST_TEAR, Potions.REGENERATION), Potions.LONG_REGENERATION, Potions.STRONG_REGENERATION);
        add("strength", Potions.STRENGTH, awkward(Items.BLAZE_POWDER, Potions.STRENGTH), Potions.LONG_STRENGTH, Potions.STRONG_STRENGTH);
        add("speed", Potions.SWIFTNESS, awkward(Items.SUGAR, Potions.SWIFTNESS), Potions.LONG_SWIFTNESS, Potions.STRONG_SWIFTNESS);
        add("leaping", Potions.LEAPING, awkward(Items.RABBIT_FOOT, Potions.LEAPING), Potions.LONG_LEAPING, Potions.STRONG_LEAPING);
        add("fire", Potions.FIRE_RESISTANCE, awkward(Items.MAGMA_CREAM, Potions.FIRE_RESISTANCE), Potions.LONG_FIRE_RESISTANCE, null);
        add("water_breathing", Potions.WATER_BREATHING, awkward(Items.PUFFERFISH, Potions.WATER_BREATHING), Potions.LONG_WATER_BREATHING, null);
        add("night_vision", Potions.NIGHT_VISION, awkward(Items.GOLDEN_CARROT, Potions.NIGHT_VISION), Potions.LONG_NIGHT_VISION, null);
        add("slow_falling", Potions.SLOW_FALLING, awkward(Items.PHANTOM_MEMBRANE, Potions.SLOW_FALLING), Potions.LONG_SLOW_FALLING, null);
        add("turtle", Potions.TURTLE_MASTER, awkward(Items.TURTLE_HELMET, Potions.TURTLE_MASTER), Potions.LONG_TURTLE_MASTER, Potions.STRONG_TURTLE_MASTER);
        add("poison", Potions.POISON, awkward(Items.SPIDER_EYE, Potions.POISON), Potions.LONG_POISON, Potions.STRONG_POISON);
        add("harming", Potions.HARMING, corrupted("healing", Potions.HARMING), null, Potions.STRONG_HARMING);
        add("slowness", Potions.SLOWNESS, corrupted("speed", Potions.SLOWNESS), Potions.LONG_SLOWNESS, Potions.STRONG_SLOWNESS);
        add("invisibility", Potions.INVISIBILITY, corrupted("night_vision", Potions.INVISIBILITY), Potions.LONG_INVISIBILITY, null);
        add("weakness", Potions.WEAKNESS, List.of(new Step(Potions.WATER, Items.FERMENTED_SPIDER_EYE, Potions.WEAKNESS)), Potions.LONG_WEAKNESS, null);
        add("wind", Potions.WIND_CHARGED, awkward(Items.BREEZE_ROD, Potions.WIND_CHARGED), null, null);
        add("weaving", Potions.WEAVING, awkward(Items.COBWEB, Potions.WEAVING), null, null);
        add("oozing", Potions.OOZING, awkward(Items.SLIME_BLOCK, Potions.OOZING), null, null);
        add("infested", Potions.INFESTED, awkward(Items.STONE, Potions.INFESTED), null, null);
    }
}
