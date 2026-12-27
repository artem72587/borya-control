package ua.borya.control;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.item.Item;
import net.minecraft.item.Items;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** CONTROLLER: клас кожного бота, config/borya_roles.json */
final class Roles {
    enum Role {
        NONE("без класу"), DEFENDER("захисник"), FARMER("фермер"), MINER("добувач"),
        BUILDER("будівельник"), HEALER("лікар"), LOOTER("лутер");

        final String title;

        Role(String title) {
            this.title = title;
        }

        Item icon() {
            return switch (this) {
                case NONE -> Items.PAPER;
                case DEFENDER -> Items.IRON_SWORD;
                case FARMER -> Items.WHEAT;
                case MINER -> Items.IRON_PICKAXE;
                case BUILDER -> Items.BRICKS;
                case HEALER -> Items.GOLDEN_APPLE;
                case LOOTER -> Items.CHEST;
            };
        }
    }

    private static final Gson GSON = new Gson();
    private static Map<String, String> roles;

    private Roles() {}

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("borya_roles.json");
    }

    private static Map<String, String> roles() {
        if (roles != null) return roles;
        try {
            if (Files.exists(file())) {
                roles = GSON.fromJson(Files.readString(file(), StandardCharsets.UTF_8),
                        new TypeToken<HashMap<String, String>>() {}.getType());
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("[borya] borya_roles.json: " + e);
        }
        if (roles == null) roles = new HashMap<>();
        return roles;
    }

    static Role get(String bot) {
        String name = roles().get(bot.toLowerCase());
        for (Role role : Role.values()) {
            if (role.name().equals(name)) return role;
        }
        return Role.NONE;
    }

    static void next(String bot) {
        Role role = Role.values()[(get(bot).ordinal() + 1) % Role.values().length];
        roles().put(bot.toLowerCase(), role.name());
        try {
            Files.writeString(file(), GSON.toJson(roles), StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.err.println("[borya] borya_roles.json: " + e);
        }
    }
}
