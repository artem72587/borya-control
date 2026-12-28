package ua.borya.control;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.minecraft.client.MinecraftClient;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** BOT: слово «рейд» у чаті від своїх -> /clan home і захист бази. */
final class Raid {
    /** рядок чату: значок Нік » текст */
    private static final Pattern LINE = Pattern.compile("([A-Za-z0-9_]{3,16})\\s*»\\s*(.*)");
    private static final Pattern WORD = Pattern.compile("(?<!\\p{L})рейд(?!\\p{L})",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final int RADIUS = 24;

    private static int pending;
    private static long lastAt;

    private Raid() {}

    static void cancel() {
        pending = 0;
    }

    static void chat(MinecraftClient client, BotBrain brain, String text) {
        Config config = BoryaControlClient.config;
        if (!config.chatOrders || !config.fromClanChat(text) || client.player == null || System.currentTimeMillis() - lastAt < 60_000) return;
        Matcher line = LINE.matcher(text);
        if (!line.find() || !WORD.matcher(line.group(2)).find()) return;
        String sender = line.group(1);
        if (!sender.equalsIgnoreCase(config.owner) && !config.isTeammate(sender)) return;
        if (brain.status(client).get("task").getAsString().startsWith("ручне")) return;
        lastAt = System.currentTimeMillis();
        brain.stop();
        client.player.networkHandler.sendChatCommand("clan home");
        pending = 160;
        report("Рейд від " + sender + ": повертаюся на базу");
    }

    /** Після телепорту починає охороняти коло навколо бази. */
    static void tick(MinecraftClient client, BotBrain brain) {
        if (pending == 0 || client.player == null || --pending > 0) return;
        Config config = BoryaControlClient.config;
        Gson gson = new Gson();
        Set<String> team = new LinkedHashSet<>(config.teammates);
        team.addAll(config.clan);
        JsonObject order = new JsonObject();
        order.addProperty("type", "zone");
        order.addProperty("arg", client.player.getX() + " " + client.player.getY() + " "
                + client.player.getZ() + " " + RADIUS);
        order.addProperty("owner", config.owner);
        order.add("bots", new com.google.gson.JsonArray());
        order.add("enemies", gson.toJsonTree(config.enemies));
        order.addProperty("autoDefend", config.autoDefend);
        order.addProperty("chatOrders", config.chatOrders);
        order.add("team", gson.toJsonTree(team));
        order.add("say", gson.toJsonTree(config.say));
        order.addProperty("sellCommand", config.sellCommand);
        order.addProperty("sellSlots", config.sellSlots);
        order.addProperty("autoSell", config.autoSell);
        order.addProperty("clanTag", config.clanTag);
        order.addProperty("weapon", config.weapon);
        order.add("noBreak", gson.toJsonTree(config.noBreak));
        report(brain.handle(client, order));
    }

    private static void report(String text) {
        JsonObject message = new JsonObject();
        message.addProperty("type", "result");
        message.addProperty("text", text);
        BoryaControlClient.reply(message);
    }
}
