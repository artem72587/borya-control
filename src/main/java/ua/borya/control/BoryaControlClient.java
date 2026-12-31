package ua.borya.control;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Path;

public final class BoryaControlClient implements ClientModInitializer {
    private static final Gson GSON = new Gson();
    private static final KeyBinding.Category CATEGORY =
            KeyBinding.Category.create(net.minecraft.util.Identifier.of("borya_control", "main"));

    static Config config;
    static Link link;
    /** нік бота -> останній статус */
    static final java.util.Map<String, BotInfo> bots = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    /** кому йдуть команди; порожньо = всім */
    static final java.util.Set<String> selected = new java.util.LinkedHashSet<>();
    static boolean scheduleRunning;
    private static final java.util.Map<String, java.util.List<String>> spares = new java.util.HashMap<>();
    private static final java.util.Map<String, Long> shared = new java.util.HashMap<>();

    /** Бот просить те, чого бракує; шукаємо, хто має зайве. */
    private static void share(String name, JsonObject status) {
        spares.put(name, strings(status, "spare"));
        if (!config.share) return;
        long now = System.currentTimeMillis();
        dropStale();
        for (String need : strings(status, "need")) {
            if (now < shared.getOrDefault(name + " " + need, 0L)) continue;
            var donors = new java.util.ArrayList<>(bots.keySet().stream()
                    .filter(d -> !d.equalsIgnoreCase(name) && spares.getOrDefault(d, java.util.List.of()).contains(need)
                            && now >= shared.getOrDefault("donor " + d, 0L)).toList());
            if (donors.isEmpty()) continue;
            java.util.Collections.shuffle(donors);
            String donor = donors.get(0);
            shared.put(name + " " + need, now + 8000);
            shared.put("donor " + donor, now + 4000);
            sendTo(donor, "give", name + " " + need);
            return;
        }
    }

    private static java.util.List<String> strings(JsonObject object, String key) {
        var result = new java.util.ArrayList<String>();
        if (object.has(key)) object.getAsJsonArray(key).forEach(e -> result.add(e.getAsString()));
        return result;
    }
    private static long statsIgnoreUntil;

    /** Додає приріст від бота, тож перезахід бота не обнуляє підсумок. */
    private static void count(String name, com.google.gson.JsonArray mined) {
        if (System.currentTimeMillis() < statsIgnoreUntil) return;
        int[] values = config.stats.computeIfAbsent(name, n -> new int[6]);
        boolean changed = false;
        for (int i = 0; i < 3; i++) {
            int now = mined.get(i).getAsInt();
            int last = values[3 + i];
            if (now == last) continue;
            values[i] += now > last ? now - last : now;
            values[3 + i] = now;
            changed = true;
        }
        if (changed) save();
    }

    static void resetStats() {
        config.stats.clear();
        statsIgnoreUntil = System.currentTimeMillis() + 3000;
        save();
        sendTo("", "resetStats", "");
    }
    private static int scheduleStep;
    private static long scheduleAt;
    private static long assistAt;
    private static final java.util.Deque<String> accepts = new java.util.ArrayDeque<>();
    private static long acceptAt;

    static void startSchedule() {
        if (config.schedule.isEmpty()) {
            lastMessage = "Розклад порожній";
            return;
        }
        scheduleRunning = true;
        scheduleStep = 0;
        scheduleAt = 0;
    }

    private static void runSchedule() {
        if (!scheduleRunning || config.schedule.isEmpty() || System.currentTimeMillis() < scheduleAt) return;
        String step = config.schedule.get(scheduleStep % config.schedule.size());
        scheduleStep = (scheduleStep + 1) % config.schedule.size();
        String[] parts = step.split("\\|");
        String[] order = parts[0].strip().split("\\s+", 2);
        int seconds = 60;
        try {
            if (parts.length > 1) seconds = Math.max(5, Integer.parseInt(parts[1].strip()));
        } catch (NumberFormatException ignored) {
            // лишаємо хвилину
        }
        scheduleAt = System.currentTimeMillis() + seconds * 1000L;
        send(order[0], order.length > 1 ? order[1] : "");
    }

    /** Напад на власника або власником: боти допомагають. */
    private static void assist(net.minecraft.entity.Entity enemy) {
        if (!config.autoDefend || link == null || link.peerCount() == 0 || System.currentTimeMillis() < assistAt) return;
        boolean player = enemy instanceof net.minecraft.entity.player.PlayerEntity;
        if (!player && !(enemy instanceof net.minecraft.entity.mob.Monster)) return;
        if (player) {
            String name = ((net.minecraft.entity.player.PlayerEntity) enemy).getGameProfile().name();
            if (config.isTeammate(name) || bots.containsKey(name)) return;
        }
        assistAt = System.currentTimeMillis() + 1000;
        MinecraftClient client = MinecraftClient.getInstance();
        sendTo("", "assist", enemy.getUuidAsString() + " " + client.player.getX() + " "
                + client.player.getY() + " " + client.player.getZ());
    }

    private static void controllerTick(MinecraftClient client) {
        if (client.player == null) return;
        var source = client.player.getRecentDamageSource();
        if (source != null && source.getAttacker() != null && source.getAttacker() != client.player) {
            assist(source.getAttacker());
        }
        runSchedule();
        if (!accepts.isEmpty() && System.currentTimeMillis() >= acceptAt) {
            acceptAt = System.currentTimeMillis() + 2000;
            client.player.networkHandler.sendChatCommand(config.acceptCommand + " " + accepts.poll());
        }
    }

    static void reply(JsonObject message) {
        if (link != null) link.send(GSON.toJson(message));
    }

    record BotInfo(String hp, String task, long at) {}

    static void dropStale() {
        bots.values().removeIf(bot -> System.currentTimeMillis() - bot.at() > 5000);
    }

    /** Позначає істоту, на яку дивиться гравець (до 64 блоків). */
    static void mark() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null) return;
        var start = client.player.getCameraPosVec(1.0f);
        var direction = client.player.getRotationVec(1.0f).multiply(64);
        var hit = net.minecraft.entity.projectile.ProjectileUtil.raycast(client.player, start, start.add(direction),
                client.player.getBoundingBox().stretch(direction).expand(1),
                entity -> entity instanceof net.minecraft.entity.LivingEntity && !entity.isSpectator(), 64 * 64);
        if (hit == null) {
            lastMessage = "Наведіть приціл на ціль";
        } else {
            send("mark", hit.getEntity().getUuidAsString());
        }
        client.player.sendMessage(net.minecraft.text.Text.literal(lastMessage), true);
    }

    static void zone(String radius) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null) return;
        int value;
        try {
            value = Math.max(3, Math.min(64, Integer.parseInt(radius.strip())));
        } catch (NumberFormatException e) {
            lastMessage = "Радіус - це число";
            return;
        }
        send("zone", client.player.getX() + " " + client.player.getY() + " " + client.player.getZ() + " " + value);
    }

    static void markClaim() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null) return;
        config.noBreak.add((int) Math.floor(client.player.getX()) + " " + (int) Math.floor(client.player.getZ()) + " 24");
        save();
        send("team", "");
        lastMessage = "Приват позначено: 24 блоки навколо вас";
    }

    static void clearClaims() {
        config.noBreak.clear();
        config.found.clear();
        save();
        send("clearClaims", "");
        lastMessage = "Позначки приватів знято";
    }

    /** Гравець сам телепортується до бота: шле /tpa, бот приймає. */
    static void teleportToBot() {
        MinecraftClient client = MinecraftClient.getInstance();
        dropStale();
        var chosen = bots.keySet().stream().filter(n -> selected.isEmpty() || selected.contains(n)).toList();
        if (client.player == null || chosen.size() != 1) {
            lastMessage = bots.isEmpty() ? "Немає ботів" : "Виберіть одного бота в «Боти та вибір»";
            return;
        }
        String bot = chosen.get(0);
        client.player.networkHandler.sendChatCommand("tpa " + bot);
        sendTo(bot, "accept", config.acceptCommand);
        lastMessage = "Телепорт до " + bot + ", не рухайтесь";
    }

    static void takeControl() {
        if (selected.size() != 1 || !bots.containsKey(selected.iterator().next())) {
            lastMessage = "Спершу виберіть одного бота";
            return;
        }
        send("focus", "");
    }
    static String lastMessage = "";

    private static Path configFile;
    private static BotBrain brain;
    private int ticks;

    @Override
    public void onInitializeClient() {
        configFile = FabricLoader.getInstance().getConfigDir().resolve("borya_control.json");
        config = Config.load(configFile);
        config.save(configFile);
        brain = new BotBrain(config);

        KeyBinding open = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.borya_control.open", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_P, CATEGORY));

        KeyBinding markKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.borya_control.mark", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_G, CATEGORY));

        KeyBinding recordKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.borya_control.record", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, CATEGORY));
        KeyBinding camKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.borya_control.camera", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_H, CATEGORY));
        KeyBinding cornerKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.borya_control.corner", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_J, CATEGORY));
        Recorder.register();
        MarketLog.register();
        Hud.register();

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (recordKey.wasPressed()) Recorder.toggle();
            while (cornerKey.wasPressed()) Recorder.corner();
            Recorder.tick(client);
            Hud.outline(client);
            while (markKey.wasPressed()) mark();
            while (camKey.wasPressed()) {
                if (client.currentScreen == null && config.mode == Config.Mode.CONTROLLER) {
                    client.setScreen(new CamScreen());
                }
            }
            while (open.wasPressed()) {
                if (client.currentScreen == null) client.setScreen(new MenuScreen());
            }
            if (config.mode == Config.Mode.CONTROLLER) controllerTick(client);
            if (config.mode == Config.Mode.BOT) {
                Raid.tick(client, brain);
                brain.tick(client);
                if (++ticks % 10 == 0 && link != null) link.send(GSON.toJson(brain.status(client)));
            }
        });
        net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.GAME.register((text, overlay) -> {
            if (config.mode == Config.Mode.BOT && brain.serverMessage(MinecraftClient.getInstance(), text.getString())) {
                save();
            }
        });
        net.fabricmc.fabric.api.event.player.AttackEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            if (config.mode == Config.Mode.CONTROLLER && player == MinecraftClient.getInstance().player) assist(entity);
            return net.minecraft.util.ActionResult.PASS;
        });
        net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.GAME.register((text, overlay) -> {
            if (config.mode == Config.Mode.CONTROLLER && !overlay) rememberOwnLine(text.getString());
            if (config.mode == Config.Mode.BOT && !overlay) {
                brain.chat(MinecraftClient.getInstance(), null, text.getString());
                Raid.chat(MinecraftClient.getInstance(), brain, text.getString());
            }
        });
        net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.CHAT.register(
                (text, signed, sender, params, time) -> {
                    if (config.mode == Config.Mode.CONTROLLER) rememberOwnLine(text.getString());
                    if (config.mode == Config.Mode.BOT) {
                        brain.chat(MinecraftClient.getInstance(), sender == null ? null : sender.name(),
                                text.getString());
                        Raid.chat(MinecraftClient.getInstance(), brain, text.getString());
                    }
                });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> closeLink());

        restart();
    }

    static void save() {
        config.save(configFile);
    }

    private static void closeLink() {
        if (link != null) link.close();
        link = null;
    }

    static void restart() {
        Raid.cancel();
        boolean wasActive = link != null && brain.isBusy();
        closeLink();
        if (wasActive) brain.stop();
        bots.clear();
        selected.clear();
        scheduleRunning = false;
        lastMessage = "";
        if (config.mode == Config.Mode.OFF) return;

        MinecraftClient client = MinecraftClient.getInstance();
        Link[] current = new Link[1];
        // Події старого з'єднання після перезапуску ігноруються.
        java.util.function.Consumer<Runnable> onClientThread = task -> client.execute(() -> {
            if (link == current[0]) task.run();
        });
        if (config.mode == Config.Mode.CONTROLLER) {
            current[0] = Link.server(config.host, config.port,
                    line -> onClientThread.accept(() -> receive(line)),
                    () -> onClientThread.accept(() -> send("team", "")),
                    () -> {});
        } else {
            current[0] = Link.client(config.host, config.port,
                    line -> onClientThread.accept(() -> receive(line)),
                    () -> {},
                    () -> onClientThread.accept(brain::stop));
        }
        link = current[0];
    }

    /** CONTROLLER: надіслати команду боту. */
    static void send(String type, String argument) {
        sendTo(String.join(",", selected), type, argument);
    }

    static void sendTo(String to, String type, String argument) {
        if (config.mode != Config.Mode.CONTROLLER || link == null || link.peerCount() == 0) {
            lastMessage = "Бот не підключений";
            return;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        JsonObject message = new JsonObject();
        message.addProperty("type", type);
        message.addProperty("arg", argument);
        message.addProperty("owner", client.getSession().getUsername());
        dropStale();
        message.addProperty("to", type.equals("team") ? "" : to);
        java.util.Set<String> friends = new java.util.LinkedHashSet<>(config.teammates);
        friends.addAll(config.clan);
        friends.addAll(bots.keySet());
        message.add("enemies", GSON.toJsonTree(config.enemies));
        message.add("bots", GSON.toJsonTree(bots.keySet()));
        message.addProperty("autoDefend", config.autoDefend);
        message.addProperty("chatOrders", config.chatOrders);
        message.add("team", GSON.toJsonTree(friends));
        message.add("say", GSON.toJsonTree(config.say));
        message.addProperty("sellCommand", config.sellCommand);
        message.addProperty("sellSlots", config.sellSlots);
        message.addProperty("autoSell", config.autoSell);
        message.addProperty("clanTag", config.clanTag);
        message.addProperty("clanChat", config.clanChat);
        message.add("chests", GSON.toJsonTree(config.chests));
        message.add("digZones", GSON.toJsonTree(config.digZones));
        message.addProperty("digOnly", config.digOnly);
        message.addProperty("autoHome", config.autoHome);
        message.addProperty("homeCommand", config.homeCommand);
        message.addProperty("regionCheck", config.regionCheck);
        message.addProperty("weapon", config.weapon);
        message.add("noBreak", GSON.toJsonTree(config.noBreak));
        link.send(GSON.toJson(message));
        if (!type.equals("team") && !type.equals("assist") && !type.equals("give")
                && !type.equals("fetch") && !type.equals("accept")) lastMessage = "Надіслано: " + type + " " + argument;
    }

    private static void receive(String line) {
        try {
            JsonObject message = JsonParser.parseString(line).getAsJsonObject();
            String type = message.get("type").getAsString();
            if (config.mode == Config.Mode.BOT) {
                String to = message.get("to").getAsString();
                String self = MinecraftClient.getInstance().getSession().getUsername();
                if (!to.isEmpty() && java.util.Arrays.stream(to.split(",")).noneMatch(self::equalsIgnoreCase)) return;
                // наказ власника скасовує запланований захист бази
                if (!type.equals("team") && !type.equals("assist")) Raid.cancel();
                String result = brain.handle(MinecraftClient.getInstance(), message);
                if (!result.isEmpty()) {
                    JsonObject reply = new JsonObject();
                    reply.addProperty("type", "result");
                    reply.addProperty("text", result);
                    link.send(GSON.toJson(reply));
                    lastMessage = result;
                }
            } else if (type.equals("have")) {
                ResourceScreen.have(message.get("list").getAsString());
            } else if (type.equals("status")) {
                share(message.get("name").getAsString(), message);

                if (message.has("mined")) {
                    count(message.get("name").getAsString(), message.getAsJsonArray("mined"));
                }
                bots.put(message.get("name").getAsString(), new BotInfo(message.get("hp").getAsString(),
                        message.get("task").getAsString(), System.currentTimeMillis()));
            } else if (type.equals("gave")) {
                sendTo(message.get("to").getAsString(), "fetch", "");
            } else if (type.equals("tpa")) {
                if (config.autoAccept) accepts.add(message.get("name").getAsString());
            } else if (type.equals("help")) {
                lastMessage = message.get("name").getAsString() + " кличе на допомогу!";
                if (config.autoDefend) sendTo("", "assist", message.get("arg").getAsString());
            } else if (type.equals("result")) {
                lastMessage = message.get("text").getAsString();
            }
        } catch (RuntimeException e) {
            lastMessage = "Некоректне повідомлення: " + e.getMessage();
        }
    }

    /** останній рядок чату, який написав сам власник */
    private static String ownLine = "";

    private static void rememberOwnLine(String text) {
        var self = MinecraftClient.getInstance().player;
        if (self == null) return;
        String clean = net.minecraft.util.Formatting.strip(text).strip();
        int arrow = clean.indexOf('»');
        if (arrow > 0 && clean.substring(0, arrow).strip().toLowerCase()
                .endsWith(self.getGameProfile().name().toLowerCase())) {
            ownLine = clean;
        }
    }

    /** Значок, з якого починається останній власний рядок, або порожньо. */
    static String ownChatMark() {
        int space = ownLine.indexOf(' ');
        var self = MinecraftClient.getInstance().player;
        if (space <= 0 || self == null) return "";
        String first = ownLine.substring(0, space);
        return first.equalsIgnoreCase(self.getGameProfile().name()) ? "" : first;
    }
}
