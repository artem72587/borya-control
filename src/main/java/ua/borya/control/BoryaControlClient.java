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

    static Config config;
    static Link link;
    static String botStatus = "";
    static long botStatusAt;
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
                "key.borya_control.open", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_P, "category.borya_control"));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (open.wasPressed()) {
                if (client.currentScreen == null) client.setScreen(new BoryaControlScreen());
            }
            if (config.mode == Config.Mode.BOT) {
                brain.tick(client);
                if (++ticks % 10 == 0 && link != null) link.send(GSON.toJson(brain.status(client)));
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
        botStatus = "";
        botStatusAt = 0;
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
                    () -> onClientThread.accept(() -> botStatus = ""));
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
        message.add("team", GSON.toJsonTree(config.teammates));
        link.send(GSON.toJson(message));
        if (!type.equals("team")) lastMessage = "Надіслано: " + type + " " + argument;
    }

    private static void receive(String line) {
        try {
            JsonObject message = JsonParser.parseString(line).getAsJsonObject();
            String type = message.get("type").getAsString();
            if (config.mode == Config.Mode.BOT) {
                String result = brain.handle(MinecraftClient.getInstance(), message);
                if (!result.isEmpty()) {
                    JsonObject reply = new JsonObject();
                    reply.addProperty("type", "result");
                    reply.addProperty("text", result);
                    link.send(GSON.toJson(reply));
                    lastMessage = result;
                }
            } else if (type.equals("status")) {
                botStatus = message.get("name").getAsString()
                        + " | HP " + message.get("hp").getAsString()
                        + " | " + message.get("task").getAsString();
                botStatusAt = System.currentTimeMillis();
            } else if (type.equals("result")) {
                lastMessage = message.get("text").getAsString();
            }
        } catch (RuntimeException e) {
            lastMessage = "Некоректне повідомлення: " + e.getMessage();
        }
    }
}
