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
    public Set<String> clan = new LinkedHashSet<>();
    public Set<String> enemies = new LinkedHashSet<>();
    /** відбиватися від нападників і допомагати власнику */
    public boolean autoDefend = true;
    /** слухати «захисти мене», «тпа» в чаті від своїх */
    public boolean chatOrders = true;
    /** бот запам'ятовує власника між запусками */
    public String owner = "";
    /** позначка, яка є лише в рядках кланового чату; порожньо = будь-який чат */
    public String clanChat = "";
    /** перед копанням питати сервер, чий тут регіон */
    public boolean regionCheck;
    public String regionCommand = "rg info";
    /** позначені скрині: "x y z potions|storage|farm" */
    public Set<String> chests = new LinkedHashSet<>();
    /** де копати можна: "x1 z1 x2 z2" */
    public Set<String> digZones = new LinkedHashSet<>();
    public boolean digOnly;
    /** бот сам тікає додому: мало HP, повний інвентар, після смерті */
    public boolean autoHome;
    public String homeCommand = "home";
    /** фарм тикв: куди тепатися і чим продавати */
    public String farmWarp = "warp farm";
    public String farmSell = "sell farm";
    /** остання «Будувати тут»: файл і координати, щоб полагодити */
    public String baseBuild = "";
    /** боти діляться їжею та спорядженням */
    public boolean share = true;
    /** список ботів на екрані */
    public boolean hud = true;
    /** нік бота -> {залізо, алмази, незерит, останні три значення від бота} */
    public java.util.Map<String, int[]> stats = new java.util.TreeMap<>();
    /** кроки тіні-задачі */
    public java.util.List<String> macro = new java.util.ArrayList<>();
    public boolean macroLoop = false;
    /** набросок: "dx dy dz блок" */
    public java.util.List<String> blueprint = new java.util.ArrayList<>();
    /** CONTROLLER: автоматично приймати тпа від ботів */
    public boolean autoAccept = true;
    public String acceptCommand = "tpaccept";
    /** кроки розкладу: "дія аргумент|секунди" */
    public java.util.List<String> schedule = new java.util.ArrayList<>();
    /** привати, позначені вручну: "x z радіус" */
    public Set<String> noBreak = new LinkedHashSet<>();
    /** привати, які бот виявив сам за відмовою сервера */
    public Set<String> found = new LinkedHashSet<>();
    /** частини повідомлень сервера про заборону ламати */
    public java.util.List<String> denyPhrases = new java.util.ArrayList<>(java.util.List.of(
            "can't break", "cannot break", "can't place", "can't do that here", "protected",
            "не можете", "не можешь", "нельзя", "не можна", "запривачен", "запривачено", "чужой приват", "чужий приват"));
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
        if (config.noBreak == null) config.noBreak = new LinkedHashSet<>();
        if (config.found == null) config.found = new LinkedHashSet<>();
        if (config.denyPhrases == null) config.denyPhrases = new java.util.ArrayList<>();
        if (config.clan == null) config.clan = new LinkedHashSet<>();
        if (config.enemies == null) config.enemies = new LinkedHashSet<>();
        if (config.owner == null) config.owner = "";
        if (config.acceptCommand == null) config.acceptCommand = "tpaccept";
        if (config.schedule == null) config.schedule = new java.util.ArrayList<>();
        if (config.macro == null) config.macro = new java.util.ArrayList<>();
        if (config.blueprint == null) config.blueprint = new java.util.ArrayList<>();
        if (config.stats == null) config.stats = new java.util.TreeMap<>();
        config.stats.values().removeIf(v -> v == null || v.length != 6);
        if (config.clanChat == null) config.clanChat = "";
        if (config.farmWarp == null) config.farmWarp = "warp farm";
        if (config.farmSell == null || config.farmSell.isBlank()) config.farmSell = "sell farm";
        if (config.baseBuild == null) config.baseBuild = "";
        if (config.homeCommand == null || config.homeCommand.isBlank()
                || config.homeCommand.matches("(?i)(l|log|login|reg|register)( .*)?")) config.homeCommand = "home";
        if (config.chests == null) config.chests = new LinkedHashSet<>();
        if (config.digZones == null) config.digZones = new LinkedHashSet<>();
        if (config.regionCommand == null || config.regionCommand.isBlank()
                || config.regionCommand.matches("(?i)(l|log|login|reg|register)( .*)?")) config.regionCommand = "rg info";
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

    static boolean inside(String zone, double x, double z) {
        String[] p = zone.split(" ");
        int x1 = Integer.parseInt(p[0]), z1 = Integer.parseInt(p[1]);
        int x2 = Integer.parseInt(p[2]), z2 = Integer.parseInt(p[3]);
        return x >= Math.min(x1, x2) && x < Math.max(x1, x2) + 1 && z >= Math.min(z1, z2) && z < Math.max(z1, z2) + 1;
    }

    public boolean inDigZone(double x, double z) {
        return digZones.stream().anyMatch(zone -> inside(zone, x, z));
    }

    public boolean isProtected(double x, double z) {
        if (digOnly && !inDigZone(x, z)) return true;
        return java.util.stream.Stream.concat(noBreak.stream(), found.stream()).anyMatch(zone -> {
            String[] p = zone.split(" ");
            double dx = x - Double.parseDouble(p[0]);
            double dz = z - Double.parseDouble(p[1]);
            double r = Double.parseDouble(p[2]);
            return dx * dx + dz * dz <= r * r;
        });
    }

    public boolean isDenial(String message) {
        String text = message.toLowerCase();
        return denyPhrases.stream().anyMatch(phrase -> !phrase.isBlank() && text.contains(phrase.toLowerCase()));
    }

    private static boolean has(Set<String> set, String name) {
        return set.stream().anyMatch(t -> t.equalsIgnoreCase(name));
    }

    public boolean fromClanChat(String line) {
        if (clanChat.isBlank()) return true;
        String clean = net.minecraft.util.Formatting.strip(line).strip().toLowerCase();
        String mark = clanChat.toLowerCase();
        if (clean.startsWith(mark)) return true;
        // значок має стояти на початку, а слово - будь-де перед текстом
        if (mark.codePoints().noneMatch(Character::isLetter)) return false;
        int at = clean.indexOf('»');
        return (at < 0 ? clean : clean.substring(0, at)).contains(mark);
    }

    public boolean isTeammate(String name) {
        return has(teammates, name) || has(clan, name);
    }

    public boolean isEnemy(String name) {
        return has(enemies, name);
    }

    public String group(String name) {
        return has(teammates, name) ? "Друг" : has(clan, name) ? "Клан" : has(enemies, name) ? "Ворог" : "-";
    }

    /** - -> Друг -> Клан -> Ворог -> - */
    public void nextGroup(String name) {
        String current = group(name);
        teammates.removeIf(t -> t.equalsIgnoreCase(name));
        clan.removeIf(t -> t.equalsIgnoreCase(name));
        enemies.removeIf(t -> t.equalsIgnoreCase(name));
        if (current.equals("-")) teammates.add(name);
        else if (current.equals("Друг")) clan.add(name);
        else if (current.equals("Клан")) enemies.add(name);
    }

    public void toggleTeammate(String name) {
        if (!teammates.removeIf(t -> t.equalsIgnoreCase(name))) teammates.add(name);
    }
}
