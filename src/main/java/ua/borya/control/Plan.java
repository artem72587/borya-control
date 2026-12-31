package ua.borya.control;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

/** З чого і як робиться будівельний матеріал. */
final class Plan {
    /** @param furnace плавити чи крафтити; @param perItem скільки сировини на одну штуку */
    private record Rule(boolean furnace, String input, double perItem) {}

    /** @param kind mine, smelt або craft; для mine item - це блок, а input - те, що з нього випадає */
    record Step(String kind, String item, String input, int count) {}

    private Plan() {
    }

    private static Rule rule(String item) {
        return switch (item) {
            case "stone" -> new Rule(true, "cobblestone", 1);
            case "smooth_stone" -> new Rule(true, "stone", 1);
            case "smooth_stone_slab" -> new Rule(false, "smooth_stone", 0.5);
            case "stone_bricks" -> new Rule(false, "stone", 1);
            case "cracked_stone_bricks" -> new Rule(true, "stone_bricks", 1);
            case "stone_brick_stairs" -> new Rule(false, "stone_bricks", 1.5);
            case "stone_brick_slab" -> new Rule(false, "stone_bricks", 0.5);
            case "stone_brick_wall" -> new Rule(false, "stone_bricks", 1);
            case "cobblestone_stairs" -> new Rule(false, "cobblestone", 1.5);
            case "cobblestone_slab" -> new Rule(false, "cobblestone", 0.5);
            case "cobblestone_wall" -> new Rule(false, "cobblestone", 1);
            case "polished_andesite" -> new Rule(false, "andesite", 1);
            case "polished_diorite" -> new Rule(false, "diorite", 1);
            case "polished_granite" -> new Rule(false, "granite", 1);
            case "deepslate" -> new Rule(true, "cobbled_deepslate", 1);
            case "polished_deepslate" -> new Rule(false, "cobbled_deepslate", 1);
            case "deepslate_bricks" -> new Rule(false, "polished_deepslate", 1);
            case "deepslate_tiles" -> new Rule(false, "deepslate_bricks", 1);
            case "glass" -> new Rule(true, "sand", 1);
            case "glass_pane" -> new Rule(false, "glass", 0.375);
            case "brick" -> new Rule(true, "clay_ball", 1);
            case "bricks" -> new Rule(false, "brick", 4);
            case "charcoal" -> new Rule(true, "oak_log", 1);
            case "stick" -> new Rule(false, "oak_planks", 0.5);
            default -> wood(item);
        };
    }

    private static Rule wood(String item) {
        for (String type : new String[]{"oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry"}) {
            if (item.equals(type + "_planks")) return new Rule(false, type + "_log", 0.25);
            if (item.equals(type + "_stairs")) return new Rule(false, type + "_planks", 1.5);
            if (item.equals(type + "_slab")) return new Rule(false, type + "_planks", 0.5);
        }
        return null;
    }

    /** Який блок копати, щоб отримати сировину, або null. */
    private static String source(String item) {
        return switch (item) {
            case "cobblestone" -> "stone";
            case "cobbled_deepslate" -> "deepslate";
            case "clay_ball" -> "clay";
            case "andesite", "diorite", "granite", "sand", "gravel", "dirt", "obsidian", "netherrack" -> item;
            default -> item.endsWith("_log") ? item : null;
        };
    }

    /**
     * Кроки від того, що вже є, до потрібного предмета.
     * @param have скільки предмета бот має в інвентарі та бачив на складі
     */
    static List<Step> steps(String item, int count, ToIntFunction<String> have) {
        List<Step> result = new ArrayList<>();
        Rule rule = rule(item);
        if (rule == null) {
            result.add(new Step("craft", item, "", count));
            return result;
        }
        int need = (int) Math.ceil(count * rule.perItem());
        int missing = need - have.applyAsInt(rule.input());
        if (missing > 0 && rule(rule.input()) != null) result.addAll(steps(rule.input(), missing, have));
        result.add(new Step(rule.furnace() ? "smelt" : "craft", item, rule.input(), rule.furnace() ? need : count));
        return result;
    }

    /**
     * Увесь список матеріалів: спершу все добути, потім переплавити й скрафтити.
     * @param unknown сюди потрапляє те, чого бот сам не добуде, з кількістю
     */
    static List<Step> all(Map<String, Integer> wanted, ToIntFunction<String> have, Map<String, Integer> unknown) {
        Map<String, Integer> need = new LinkedHashMap<>();
        Map<String, Integer> depth = new LinkedHashMap<>();
        wanted.forEach((item, count) -> demand(item, count, need, depth));
        List<Step> result = new ArrayList<>();
        List<String> made = new ArrayList<>();
        need.forEach((item, count) -> {
            int missing = count - have.applyAsInt(item);
            if (missing <= 0) return;
            if (rule(item) != null) made.add(item);
            else if (source(item) != null) result.add(new Step("mine", source(item), item, missing));
            else unknown.put(item, missing);
        });
        // чим ближче до сировини, тим раніше
        made.sort((a, b) -> depth.get(b) - depth.get(a));
        for (String item : made) {
            Rule rule = rule(item);
            int missing = need.get(item) - have.applyAsInt(item);
            result.add(new Step(rule.furnace() ? "smelt" : "craft", item, rule.input(),
                    rule.furnace() ? (int) Math.ceil(missing * rule.perItem()) : missing));
        }
        return result;
    }

    private static void demand(String item, int count, Map<String, Integer> need, Map<String, Integer> depth) {
        need.merge(item, count, Integer::sum);
        depth.putIfAbsent(item, 0);
        Rule rule = rule(item);
        if (rule == null) return;
        demand(rule.input(), (int) Math.ceil(count * rule.perItem()), need, depth);
        depth.merge(rule.input(), depth.get(item) + 1, Math::max);
    }
}
