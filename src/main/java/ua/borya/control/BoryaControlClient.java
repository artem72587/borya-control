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
    static String selected = "";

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

    static void takeControl() {
        if (selected.isEmpty() || !bots.containsKey(selected)) {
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

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (markKey.wasPressed()) mark();
            while (open.wasPressed()) {
                if (client.currentScreen == null) client.setScreen(new BoryaControlScreen());
            }
            if (config.mode == Config.Mode.BOT) {
                brain.tick(client);
                if (++ticks % 10 == 0 && link != null) link.send(GSON.toJson(brain.status(client)));
            }
        });
        net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.GAME.register((text, overlay) -> {
            if (config.mode == Config.Mode.BOT && brain.serverMessage(MinecraftClient.getInstance(), text.getString())) {
                save();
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
        boolean wasActive = link != null && brain.isBusy();
        closeLink();
        if (wasActive) brain.stop();
        bots.clear();
        selected = "";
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
        message.addProperty("to", type.equals("team") ? "" : selected);
        java.util.Set<String> friends = new java.util.LinkedHashSet<>(config.teammates);
        friends.addAll(bots.keySet());
        message.add("team", GSON.toJsonTree(friends));
        message.add("say", GSON.toJsonTree(config.say));
        message.addProperty("sellCommand", config.sellCommand);
        message.addProperty("sellSlots", config.sellSlots);
        message.addProperty("autoSell", config.autoSell);
        message.addProperty("clanTag", config.clanTag);
        message.addProperty("weapon", config.weapon);
        message.add("noBreak", GSON.toJsonTree(config.noBreak));
        link.send(GSON.toJson(message));
        if (!type.equals("team")) lastMessage = "Надіслано: " + type + " " + argument;
    }

    private static void receive(String line) {
        try {
            JsonObject message = JsonParser.parseString(line).getAsJsonObject();
            String type = message.get("type").getAsString();
            if (config.mode == Config.Mode.BOT) {
                String to = message.get("to").getAsString();
                String self = MinecraftClient.getInstance().getSession().getUsername();
                if (!to.isEmpty() && !to.equalsIgnoreCase(self)) return;
                String result = brain.handle(MinecraftClient.getInstance(), message);
                if (!result.isEmpty()) {
                    JsonObject reply = new JsonObject();
                    reply.addProperty("type", "result");
                    reply.addProperty("text", result);
                    link.send(GSON.toJson(reply));
                    lastMessage = result;
                }
            } else if (type.equals("status")) {
                bots.put(message.get("name").getAsString(), new BotInfo(message.get("hp").getAsString(),
                        message.get("task").getAsString(), System.currentTimeMillis()));
            } else if (type.equals("result")) {
                lastMessage = message.get("text").getAsString();
            }
        } catch (RuntimeException e) {
            lastMessage = "Некоректне повідомлення: " + e.getMessage();
        }
    }
}
