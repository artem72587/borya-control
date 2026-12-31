package ua.borya.control;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;

/** З чого і як робиться будівельний матеріал. */
final class Plan {
    /** @param furnace плавити чи крафтити; @param perItem скільки сировини на одну штуку */
    private record Rule(boolean furnace, String input, double perItem) {}

    record Step(boolean furnace, String item, String input, int count) {}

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

    /**
     * Кроки від того, що вже є, до потрібного предмета.
     * @param have скільки предмета бот має в інвентарі та бачив на складі
     */
    static List<Step> steps(String item, int count, ToIntFunction<String> have) {
        List<Step> result = new ArrayList<>();
        Rule rule = rule(item);
        if (rule == null) {
            result.add(new Step(false, item, "", count));
            return result;
        }
        int need = (int) Math.ceil(count * rule.perItem());
        int missing = need - have.applyAsInt(rule.input());
        if (missing > 0 && rule(rule.input()) != null) result.addAll(steps(rule.input(), missing, have));
        result.add(new Step(rule.furnace(), item, rule.input(), rule.furnace() ? need : count));
        return result;
    }
}
