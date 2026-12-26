package ua.borya.control;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;

public final class Config {
    public enum Mode { CONTROLLER, BOT, OFF }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public Mode mode = Mode.OFF;
    public String host = "127.0.0.1";
    public int port = 25599;
    /** з якого HP бот відступає (20 = повне) */
    public int retreatHp = 8;
    /** про що бот пише власнику: work, fight, danger, loot */
    public Set<String> say = new LinkedHashSet<>(java.util.List.of("danger"));
    public String sellCommand = "";
    public String sellSlots = "";
    public boolean autoSell = false;
    /** тег клану в ніку/табі, напр. [ABC] */
    public String clanTag = "";
    /** auto, sword або axe */
    public String weapon = "auto";
    public Set<String> teammates = new LinkedHashSet<>();

    public static Config load(Path file) {
        Config config = null;
        try {
            if (Files.exists(file)) {
                config = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), Config.class);
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("[borya] не вдалося прочитати конфіг: " + e);
        }
        if (config == null) config = new Config();
        if (config.mode == null) config.mode = Mode.OFF;
        if (config.host == null || config.host.isBlank()) config.host = "127.0.0.1";
        if (config.port < 1 || config.port > 65535) config.port = 25599;
        if (config.teammates == null) config.teammates = new LinkedHashSet<>();
        if (config.say == null) config.say = new LinkedHashSet<>();
        if (config.sellCommand == null) config.sellCommand = "";
        if (config.sellSlots == null) config.sellSlots = "";
        if (config.clanTag == null) config.clanTag = "";
        if (config.weapon == null) config.weapon = "auto";
        return config;
    }

    public void save(Path file) {
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Files.writeString(file, GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.err.println("[borya] не вдалося зберегти конфіг: " + e);
        }
    }

    public boolean isTeammate(String name) {
        return teammates.stream().anyMatch(t -> t.equalsIgnoreCase(name));
    }

    public void toggleTeammate(String name) {
        if (!teammates.removeIf(t -> t.equalsIgnoreCase(name))) teammates.add(name);
    }
}
