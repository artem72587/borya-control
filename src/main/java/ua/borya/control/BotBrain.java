package ua.borya.control;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.network.packet.c2s.play.ClientStatusC2SPacket;
import net.minecraft.stat.Stats;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.RangedAttackMob;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.EndermanEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.mob.ZombifiedPiglinEntity;
import net.minecraft.item.CrossbowItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Виконання команд на боці BOT та самозахист. */
final class BotBrain {
    private enum Combat { NONE, ATTACK, PROTECT, ZONE, MARK, FOLLOW }

    private static final double REACH = 3.0;

    private final Config config;
    private Combat combat = Combat.NONE;
    private String target = "";
    private String owner = "";
    private String task = "очікує";
    /** команда Baritone, яку треба відновити після бою */
    private String resumeCommand = "";
    private UUID marked;
    private Chores chore;
    private long saidAt = -10_000;
    private long potionAt = -10_000;
    private long shieldUntil;
    private int deadTicks;
    private LivingEntity lastVictim;
    private Vec3d lootAt;
    private long lootUntil;
    private boolean returning;
    private boolean backing;
    private boolean driving;
    private boolean drove;
    private Boolean terrain;
    private long brokeAt = -10_000;
    private final java.util.Map<UUID, Long> foes = new java.util.HashMap<>();
    private Vec3d rally;
    private long rallyUntil;
    private long stillUntil;
    private long homeAt = -10_000;
    /** кроки, що лишилися в замовленні «Зробити» */
    private final List<Plan.Step> plan = new ArrayList<>();
    private String made = "";
    private String planTravel = "warp mine";
    private String planHome = "home";
    private long helpAt = -10_000;
    private long chatAt = -10_000;
    private boolean surrounded;
    private boolean diedProtecting;
    private int hits;
    private String giveTo = "";
    private String giveWhat = "";
    private long giveAt;
    private long fetchUntil;
    private String acceptCommand = "";
    private int acceptIn;
    /** ніки всіх ботів, щоб кожен мав своє місце */
    private final List<String> squad = new ArrayList<>();
    private final int[] minedBase = new int[3];
    private Object statsConnection;
    private int statsAge;
    private boolean statsReady;
    private Vec3d stuckFrom;
    private long stuckSince;
    private long walkUntil;
    private String requestFrom = "";
    private String requestWhat = "";
    private long requestUntil;
    private long requestAt;
    private final Ride ride = new Ride();
    private final List<String> regionReply = new ArrayList<>();
    private long regionUntil;
    private JsonObject regionOrder;
    private boolean regionApproved;
    private Vec3d regionAt;
    private boolean floating;
    private String rideOrder = "";
    private String note = "";
    private long noteUntil;
    private long storeAt;
    private boolean direct;
    private long runupUntil;
    private Vec3d zone;
    private double zoneRadius;
    private boolean paused;
    /** користувач керує ботом сам */
    private boolean manual;
    private boolean interrupted;
    private boolean retreating;
    private boolean eating;
    private String danger = "";
    private String lastPath = "";
    private long tick;
    private long pathAt;
    private long warnedAt = -10_000;

    BotBrain(Config config) {
        this.config = config;
    }

    boolean isBusy() {
        return combat != Combat.NONE || !task.equals("очікує");
    }

    void stop() {
        combat = Combat.NONE;
        paused = false;
        retreating = false;
        interrupted = false;
        eating = false;
        marked = null;
        zone = null;
        resumeCommand = "";
        lastPath = "";
        task = "очікує";
        lastVictim = null;
        lootAt = null;
        returning = false;
        backing(MinecraftClient.getInstance(), false);
        if (chore != null) chore.reset(MinecraftClient.getInstance());
        chore = null;
        plan.clear();
        release(MinecraftClient.getInstance());
        BaritoneBridge.execute("stop");
    }

    String handle(MinecraftClient client, JsonObject message) {
        String type = message.get("type").getAsString();
        String arg = message.get("arg").getAsString().strip();
        owner = message.get("owner").getAsString();
        if (!owner.equals(config.owner)) {
            config.owner = owner;
            BoryaControlClient.save();
        }
        config.enemies.clear();
        for (JsonElement name : message.getAsJsonArray("enemies")) config.enemies.add(name.getAsString());
        config.autoDefend = message.get("autoDefend").getAsBoolean();
        config.chatOrders = message.get("chatOrders").getAsBoolean();
        config.clan.clear();
        config.teammates.clear();
        for (JsonElement name : message.getAsJsonArray("team")) config.teammates.add(name.getAsString());

        config.say.clear();
        for (JsonElement topic : message.getAsJsonArray("say")) config.say.add(topic.getAsString());
        config.sellCommand = message.get("sellCommand").getAsString();
        config.sellSlots = message.get("sellSlots").getAsString();
        config.autoSell = message.get("autoSell").getAsBoolean();
        config.clanTag = message.get("clanTag").getAsString();
        config.weapon = message.get("weapon").getAsString();
        if (message.has("clanChat")) config.clanChat = message.get("clanChat").getAsString();
        if (message.has("regionCheck")) config.regionCheck = message.get("regionCheck").getAsBoolean();
        if (message.has("chests")) {
            config.chests.clear();
            for (JsonElement chest : message.getAsJsonArray("chests")) config.chests.add(chest.getAsString());
            config.digZones.clear();
            for (JsonElement zone : message.getAsJsonArray("digZones")) config.digZones.add(zone.getAsString());
            config.digOnly = message.get("digOnly").getAsBoolean();
        }
        if (message.has("autoHome")) {
            config.autoHome = message.get("autoHome").getAsBoolean();
            String home = message.get("homeCommand").getAsString().replaceFirst("^/", "").strip();
            if (!home.isEmpty() && !home.matches("(?i)(l|log|login|reg|register)( .*)?")) config.homeCommand = home;
        }
        config.noBreak.clear();
        for (JsonElement claim : message.getAsJsonArray("noBreak")) config.noBreak.add(claim.getAsString());
        if (type.equals("clearClaims")) {
            config.found.clear();
            BoryaControlClient.save();
            return "";
        }
        if (type.equals("resetStats")) {
            int[] now = mined(client);
            if (now != null) System.arraycopy(now, 0, minedBase, 0, 3);
            return "";
        }
        squad.clear();
        for (JsonElement name : message.getAsJsonArray("bots")) squad.add(name.getAsString());
        if (type.equals("team")) return "";
        if (type.equals("focus")) {
            stop();
            manual = true;
            long window = client.getWindow().getHandle();
            org.lwjgl.glfw.GLFW.glfwIconifyWindow(window);
            org.lwjgl.glfw.GLFW.glfwRestoreWindow(window);
            org.lwjgl.glfw.GLFW.glfwFocusWindow(window);
            return "Вікно " + client.getSession().getUsername() + " відкрито";
        }
        // обмін речами не перебиває поточне завдання
        if (type.equals("give")) {
            String[] p = arg.split(" ");
            giveTo = p[0];
            giveWhat = p[1];
            giveAt = 0;
            return "";
        }
        if (type.equals("fetch")) {
            fetchUntil = tick + 120;
            return "";
        }
        if (type.equals("accept")) {
            // запас часу, щоб запит гравця встиг дійти до сервера
            acceptCommand = arg + " " + owner;
            acceptIn = 30;
            return "";
        }
        if (type.equals("have")) {
            StringBuilder have = new StringBuilder();
            for (String entry : arg.split(";")) {
                var id = net.minecraft.util.Identifier.tryParse(entry.split(" ")[0]);
                if (id == null || client.player == null) continue;
                var item = net.minecraft.registry.Registries.ITEM.get(id);
                int count = Chores.known(item);
                for (int i = 0; i < 36; i++) {
                    ItemStack stack = client.player.getInventory().getStack(i);
                    if (stack.isOf(item)) count += stack.getCount();
                }
                have.append(have.isEmpty() ? "" : ";").append(id).append(' ').append(count);
            }
            JsonObject reply = new JsonObject();
            reply.addProperty("type", "have");
            reply.addProperty("list", have.toString());
            BoryaControlClient.reply(reply);
            return "";
        }
        if (type.equals("ride") || type.equals("dismount")) {
            ride.mount(type.equals("ride"));
            return type.equals("ride") ? "Сідає на гаста або в човен" : "Злазить";
        }
        if (type.equals("assist")) {
            if (manual || !config.autoDefend) return "";
            String[] p = arg.split(" ");
            foes.put(UUID.fromString(p[0]), tick + 600);
            rally = new Vec3d(Double.parseDouble(p[1]), Double.parseDouble(p[2]), Double.parseDouble(p[3]));
            rallyUntil = tick + 400;
            return "";
        }
        manual = false;
        rally = null;
        stillUntil = 0;
        regionOrder = null;
        regionUntil = 0;
        if (!regionApproved) regionAt = null;
        if (type.equals("stop")) {
            foes.clear();
            stop();
            return "Зупинено";
        }
        if (client.player == null || client.world == null) return "Бот не у світі";

        boolean digging = type.equals("mine") || type.equals("farm") || type.equals("tunnel")
                || type.equals("build") || type.equals("area") || type.equals("raw") && changesBlocks(arg);
        if (digging && config.isProtected(client.player.getX(), client.player.getZ())) {
            return config.digOnly ? "Тут копати не позначено (або приват)" : "Тут приват, не копаю";
        }
        if (digging && config.regionCheck && !regionApproved
                && !config.inDigZone(client.player.getX(), client.player.getZ())) {
            regionOrder = message.deepCopy();
            askRegion(client);
            return "Перевіряю РГ...";
        }
        String result = switch (type) {
            case "ahsell" -> {
                if (!arg.matches("[1-9]\\d{0,8}")) yield "Ціна - це число";
                stop();
                int slot = Gear.best(client.player, stack -> {
                    var contents = stack.get(net.minecraft.component.DataComponentTypes.POTION_CONTENTS);
                    boolean potion = stack.isOf(Items.POTION) || stack.isOf(Items.SPLASH_POTION)
                            || stack.isOf(Items.LINGERING_POTION);
                    return potion && contents != null
                            && contents.getEffects().iterator().hasNext() ? 1 : 0;
                });
                if (slot < 0 || !Gear.hold(client, slot)) yield "Немає зілля на продаж";
                // сервер має спершу побачити зілля в руці
                acceptCommand = "ah sell " + arg;
                acceptIn = 15;
                stillUntil = tick + 30;
                yield "Виставляю зілля на аукціон за " + arg;
            }
            case "make" -> {
                String[] p = arg.split(" ");
                if (p.length < 2) yield "Вкажіть предмет і кількість";
                stop();
                plan.addAll(Plan.steps(p[0].replace("minecraft:", ""), Integer.parseInt(p[1]),
                        name -> have(client, name)));
                yield nextStep(client) ? "Бот " + task : "Не знаю такого предмета";
            }
            case "supply" -> {
                String[] p = arg.split("\\|", 3);
                if (p.length < 3) yield "Порожнє замовлення";
                stop();
                planTravel = p[0];
                planHome = p[1];
                java.util.Map<String, Integer> wanted = new java.util.LinkedHashMap<>();
                for (String entry : p[2].split(";")) {
                    String[] q = entry.split(" ");
                    if (q.length == 2 && q[1].matches("\\d{1,6}")) {
                        wanted.merge(q[0].replace("minecraft:", ""), Integer.parseInt(q[1]), Integer::sum);
                    }
                }
                java.util.Map<String, Integer> unknown = new java.util.LinkedHashMap<>();
                plan.addAll(Plan.all(wanted, name -> have(client, name), unknown));
                String rest = unknown.isEmpty() ? "" : " Сам не добуду: " + unknown.entrySet().stream()
                        .limit(6).map(e -> e.getKey() + " x" + e.getValue())
                        .collect(java.util.stream.Collectors.joining(", "));
                int count = plan.size();
                yield (nextStep(client) ? "Кроків: " + count + "." : "Робити нічого.") + rest;
            }
            case "smelt" -> {
                String[] p = arg.split(" ");
                String started = startChore(Chores.Kind.SMELT, "переплавляє " + p[0]);
                if (p.length < 2 || !chore.wantSmelt(p[0], Integer.parseInt(p[1]))) {
                    stop();
                    yield "Немає такого предмета";
                }
                yield started;
            }
            case "job" -> {
                String started = startChore(Chores.Kind.JOB, "добуває по колу");
                if (!chore.wantJob(arg)) {
                    stop();
                    yield "Не зрозумів завдання";
                }
                yield started;
            }
            case "bring" -> {
                String started = startChore(Chores.Kind.BRING, "несе ресурси");
                if (!chore.wantList(arg)) {
                    stop();
                    yield "Порожнє замовлення";
                }
                yield started;
            }
            case "store" -> startChore(Chores.Kind.STORE, "складає лут");
            case "scan" -> startChore(Chores.Kind.SCAN, "сканує склад");
            case "brew" -> {
                String[] p = arg.split(" ");
                String started = startChore(Chores.Kind.BREW, "варить зілля");
                if (p.length < 3 || !chore.wantPotion(p[0], p[1], p[2])) {
                    stop();
                    yield "Такого зілля не вмію";
                }
                yield started;
            }
            case "area" -> {
                String[] p = arg.split(" ");
                int x1 = Integer.parseInt(p[1]), z1 = Integer.parseInt(p[3]);
                int x2 = Integer.parseInt(p[4]), z2 = Integer.parseInt(p[6]);
                if (config.isProtected(x1, z1) || config.isProtected(x2, z2)
                        || config.isProtected(x1, z2) || config.isProtected(x2, z1)) {
                    yield "Ділянка в приваті, не чіпаю";
                }
                boolean dig = p[0].equals("-");
                BaritoneBridge.execute("allowInventory true");
                yield run("sel clear\nsel 1 " + p[1] + " " + p[2] + " " + p[3]
                        + "\nsel 2 " + p[4] + " " + p[5] + " " + p[6]
                        + "\nsel " + (dig ? "cleararea" : "set " + p[0]), dig ? "копає ділянку" : "будує ділянку");
            }
            case "macro" -> {
                List<String> lines = new ArrayList<>(List.of(arg.split("\n")));
                boolean loop = lines.remove(0).equals("loop");
                if (lines.isEmpty()) yield "Задача порожня";
                String started = startChore(Chores.Kind.MACRO, "виконує задачу");
                chore.macro = new Macro(lines, loop, config, this::path, this::digOne,
                        text -> announce(client, "work", text));
                yield started;
            }
            case "tpa" -> {
                String who = arg.isEmpty() ? owner : arg;
                tpa(client, who);
                yield "Прошу телепорт до " + who;
            }
            case "collect" -> startChore(Chores.Kind.COLLECT, "підбирає речі");
            case "fish" -> startChore(Chores.Kind.FISH, "рибалить");
            case "sell" -> startChore(Chores.Kind.SELL, "продає");
            case "loot" -> startChore(Chores.Kind.LOOT, "лутає скрині");
            case "craft" -> {
                String[] parts = arg.split("\\s+");
                int count = 1;
                try {
                    if (parts.length > 1) count = Math.max(1, Integer.parseInt(parts[1]));
                } catch (NumberFormatException e) {
                    yield "Кількість - це число";
                }
                String started = startChore(Chores.Kind.CRAFT, "крафтить " + parts[0]);
                if (!chore.wantItem(parts[0], count)) {
                    stop();
                    yield "Немає такого предмета: " + parts[0];
                }
                yield started;
            }
            case "command" -> {
                String command = arg.replaceFirst("^/", "");
                if (command.isEmpty() || command.matches("(?i)(l|log|login|reg|register)( .*)?")) {
                    yield "Цю команду бот не виконує";
                }
                client.player.networkHandler.sendChatCommand(command);
                yield "Виконано /" + command;
            }
            case "attack" -> {
                if (arg.isEmpty()) yield "Не вказано гравця";
                if (isFriend(arg)) yield arg + " у тімейтах або власник, не атакую";
                stop();
                combat = Combat.ATTACK;
                target = arg;
                task = "атакує " + arg;
                yield "Бот " + task;
            }
            case "protect" -> {
                stop();
                combat = Combat.PROTECT;
                target = arg.isEmpty() ? owner : arg;
                task = "захищає " + target;
                yield "Бот " + task;
            }
            case "mark" -> {
                stop();
                marked = UUID.fromString(arg);
                combat = Combat.MARK;
                task = "полює на ціль";
                yield "Бот " + task;
            }
            case "zone" -> {
                String[] parts = arg.split(" ");
                stop();
                zone = new Vec3d(Double.parseDouble(parts[0]), Double.parseDouble(parts[1]),
                        Double.parseDouble(parts[2]));
                zoneRadius = Double.parseDouble(parts[3]);
                combat = Combat.ZONE;
                task = "охороняє зону " + (int) zoneRadius;
                yield "Бот " + task;
            }
            case "follow" -> {
                stop();
                combat = Combat.FOLLOW;
                target = arg;
                task = "слідує за " + arg;
                yield "Бот " + task;
            }
            case "goto_player" -> {
                AbstractClientPlayerEntity player = findPlayer(client, arg);
                if (player == null) yield "Бот не бачить гравця " + arg;
                yield run(gotoSpot(spot(client, player.getEntityPos())), "іде до " + arg);
            }
            case "mine" -> run("mine " + arg, "добуває " + arg);
            case "goto" -> {
                String[] p = arg.split("\\s+");
                if (p.length == 3 && squad.size() > 1 && arg.matches("-?\\d+\\s+-?\\d+\\s+-?\\d+")) {
                    Vec3d center = new Vec3d(Integer.parseInt(p[0]) + 0.5, Integer.parseInt(p[1]),
                            Integer.parseInt(p[2]) + 0.5);
                    yield run(gotoSpot(spot(client, center)), "іде до " + arg);
                }
                yield run("goto " + arg, "іде до " + arg);
            }
            case "build" -> run("build " + arg, "будує " + arg);
            case "farm" -> run("farm", "ферма");
            case "tunnel" -> run("tunnel", "тунель");
            case "explore" -> run("explore", "досліджує");
            case "pause" -> {
                String error = BaritoneBridge.execute("pause");
                paused = true;
                release(client);
                yield error.isEmpty() ? "Пауза" : error;
            }
            case "resume" -> {
                String error = BaritoneBridge.execute("resume");
                paused = false;
                yield error.isEmpty() ? "Продовжує" : error;
            }
            case "raw" -> {
                stop();
                terrain(changesBlocks(arg));
                String error = BaritoneBridge.execute(arg);
                if (error.isEmpty()) {
                    task = arg;
                    resumeCommand = arg;
                }
                yield error.isEmpty() ? "Виконано: " + arg : error;
            }
            default -> "Невідома команда: " + type;
        };
        announce(client, "work", result);
        return result;
    }

    private String startChore(Chores.Kind kind, String newTask) {
        stop();
        MinecraftClient client = MinecraftClient.getInstance();
        chore = new Chores(kind, config, this::path, text -> tell(client, text));
        chore.dig = this::terrain;
        task = newTask;
        return "Бот " + newTask;
    }

    private String run(String command, String newTask) {
        stop();
        terrain(changesBlocks(command));
        String error = BaritoneBridge.execute(command);
        if (!error.isEmpty()) return error;
        task = newTask;
        resumeCommand = command;
        return "Бот " + newTask;
    }

    private boolean isFriend(String name) {
        if (name.equalsIgnoreCase(owner) || config.isTeammate(name)) return true;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null || client.player == null) return false;
        AbstractClientPlayerEntity player = findPlayer(client, name);
        if (player != null && client.player.isTeammate(player)) return true;
        if (config.clanTag.isBlank()) return false;
        String tag = config.clanTag.toLowerCase();
        if (player != null && player.getDisplayName().getString().toLowerCase().contains(tag)) return true;
        var entry = client.getNetworkHandler() == null ? null : client.getNetworkHandler().getPlayerListEntry(name);
        return entry != null && entry.getDisplayName() != null
                && entry.getDisplayName().getString().toLowerCase().contains(tag);
    }

    private static AbstractClientPlayerEntity findPlayer(MinecraftClient client, String name) {
        for (AbstractClientPlayerEntity player : client.world.getPlayers()) {
            if (player.getGameProfile().name().equalsIgnoreCase(name)) return player;
        }
        return null;
    }

    private static boolean hostile(Entity entity) {
        return entity instanceof Monster && entity instanceof LivingEntity living && living.isAlive()
                && !(entity instanceof EndermanEntity) && !(entity instanceof ZombifiedPiglinEntity);
    }

    private static boolean changesBlocks(String command) {
        return command.replaceFirst("^#", "").strip().matches("(?is)(mine|tunnel|build|farm|sel|litematica)\\b.*");
    }

    private void terrain(boolean allow) {
        if (terrain != null && terrain == allow) return;
        if (!BaritoneBridge.execute("allowBreak " + allow).isEmpty()) return;
        BaritoneBridge.execute("allowPlace " + allow);
        BaritoneBridge.execute("allowParkour true");
        BaritoneBridge.execute("allowSprint true");
        BaritoneBridge.execute("primaryTimeoutMS 150");
        terrain = allow;
    }

    void tick(MinecraftClient client) {
        drove = false;
        region(client);
        if (acceptIn > 0 && --acceptIn == 0 && client.player != null
                && !acceptCommand.matches("(?i)(l|log|login|reg|register)( .*)?")) {
            client.player.networkHandler.sendChatCommand(acceptCommand);
        }
        if (!riding(client)) think(client);
        dodge(client);
        if (!drove && driving) halt(client);
        floatUp(client);
    }

    /** Відходить з-під сталактита, що падає, а без діла - і з-під того, що висить. */
    private void dodge(MinecraftClient client) {
        ClientPlayerEntity self = client.player;
        if (manual || self == null || client.world == null || self.hasVehicle() || !self.isAlive()) return;
        boolean danger = false;
        for (Entity entity : client.world.getEntities()) {
            if (entity instanceof net.minecraft.entity.FallingBlockEntity falling
                    && falling.getBlockState().isOf(Blocks.POINTED_DRIPSTONE) && entity.getY() > self.getY()
                    && Math.abs(entity.getX() - self.getX()) < 1.2 && Math.abs(entity.getZ() - self.getZ()) < 1.2) {
                danger = true;
                break;
            }
        }
        boolean calm = chore == null && resumeCommand.isEmpty() && !drove;
        if (!danger && !(calm && hanging(client, self.getBlockPos()))) return;
        for (var side : net.minecraft.util.math.Direction.Type.HORIZONTAL) {
            double x = side.getOffsetX(), z = side.getOffsetZ();
            var next = self.getBlockPos().offset(side);
            if (!client.world.getBlockState(next).getCollisionShape(client.world, next).isEmpty()
                    || !floorAt(client, self, x, z, 1) || lavaAt(client, self, x, z, 1)
                    || hanging(client, next)) continue;
            self.setYaw((float) Math.toDegrees(Math.atan2(-x, z)));
            run(client, false);
            return;
        }
    }

    /** Чи висить сталактит над цією клітинкою. */
    private static boolean hanging(MinecraftClient client, net.minecraft.util.math.BlockPos pos) {
        for (int up = 2; up <= 12; up++) {
            var state = client.world.getBlockState(pos.up(up));
            if (state.isOf(Blocks.POINTED_DRIPSTONE)) {
                return state.get(net.minecraft.state.property.Properties.VERTICAL_DIRECTION)
                        == net.minecraft.util.math.Direction.DOWN;
            }
            if (!state.isAir()) return false;
        }
        return false;
    }

    /** Під водою без діла тримаємо стрибок, щоб виплисти. */
    private void floatUp(MinecraftClient client) {
        boolean up = !manual && chore == null && client.player != null && client.player.isSubmergedInWater()
                && !client.player.hasVehicle();
        if (up) client.options.jumpKey.setPressed(true);
        else if (floating && client.options != null && !driving) client.options.jumpKey.setPressed(false);
        floating = up;
    }

    private void askRegion(MinecraftClient client) {
        regionReply.clear();
        regionUntil = tick + 40;
        regionAt = client.player.getEntityPos();
        client.player.networkHandler.sendChatCommand(config.regionCommand);
    }

    /** Чекає відповідь сервера; під час копання перевіряє знову кожні 12 блоків. */
    private void region(MinecraftClient client) {
        if (client.player == null) return;
        if (regionUntil == 0) {
            if (config.regionCheck && regionAt != null && !manual && !paused && changesBlocks(resumeCommand)
                    && client.player.getEntityPos().distanceTo(regionAt) > 12
                    && !config.inDigZone(client.player.getX(), client.player.getZ())) {
                BaritoneBridge.execute("pause");
                askRegion(client);
            }
            return;
        }
        if (tick < regionUntil) return;
        regionUntil = 0;
        Boolean allowed = Region.allowed(regionReply, client.getSession().getUsername());
        JsonObject order = regionOrder;
        regionOrder = null;
        if (allowed != null && allowed) {
            if (order == null) {
                BaritoneBridge.execute("resume");
                return;
            }
            Vec3d at = regionAt;
            regionApproved = true;
            tell(client, handle(client, order));
            regionApproved = false;
            regionAt = at;
            return;
        }
        if (order == null) {
            stop();
            BaritoneBridge.execute("stop");
        }
        String reply = String.join(" / ", regionReply);
        tell(client, allowed != null ? "Чужий приват, не копаю"
                : reply.isEmpty() ? "Сервер не відповів на /" + config.regionCommand + ", не копаю"
                : "Не зрозумів відповідь РГ, не копаю: " + reply.substring(0, Math.min(150, reply.length())));
    }

    private static boolean fromPlayer(MinecraftClient client, String text) {
        var line = CHAT_LINE.matcher(net.minecraft.util.Formatting.strip(text));
        return line.find() && client.getNetworkHandler() != null
                && client.getNetworkHandler().getPlayerListEntry(line.group(1)) != null;
    }

    private static int have(MinecraftClient client, String name) {
        var id = net.minecraft.util.Identifier.tryParse(name);
        if (id == null || client.player == null) return 0;
        var item = net.minecraft.registry.Registries.ITEM.get(id);
        int count = Chores.known(item);
        for (int i = 0; i < 36; i++) {
            ItemStack stack = client.player.getInventory().getStack(i);
            if (stack.isOf(item)) count += stack.getCount();
        }
        return count;
    }

    private boolean nextStep(MinecraftClient client) {
        if (plan.isEmpty()) return false;
        Plan.Step step = plan.remove(0);
        Chores.Kind kind = switch (step.kind()) {
            case "mine" -> Chores.Kind.JOB;
            case "smelt" -> Chores.Kind.SMELT;
            default -> Chores.Kind.CRAFT;
        };
        chore = new Chores(kind, config, this::path, text -> tell(client, text));
        chore.dig = this::terrain;
        boolean known = switch (step.kind()) {
            case "mine" -> chore.wantJob(String.join("|", step.item(), "128", String.valueOf(step.count()),
                    planTravel, planHome));
            case "smelt" -> chore.wantSmelt(step.input(), step.count());
            default -> chore.wantItem(step.item(), step.count());
        };
        if (!known) {
            chore = null;
            plan.clear();
            return false;
        }
        made = step.kind().equals("mine") ? step.input() : step.item();
        task = switch (step.kind()) {
            case "mine" -> "добуває " + step.input();
            case "smelt" -> "переплавляє " + step.input();
            default -> "крафтить " + step.item();
        };
        return true;
    }

    /** Зупиняє все й телепортує додому; false, якщо щойно вже пробував. */
    private boolean goHome(MinecraftClient client, String why) {
        if (tick - homeAt < 600) return false;
        homeAt = tick;
        // після телепорту старе завдання не продовжуємо: інакше копав би біля бази
        stop();
        stillUntil = tick + 160;
        client.player.networkHandler.sendChatCommand(config.homeCommand);
        tell(client, why + ", телепортуюсь /" + config.homeCommand);
        return true;
    }

    private boolean riding(MinecraftClient client) {
        ClientPlayerEntity self = client.player;
        if (manual || paused || self == null || client.world == null || tick < stillUntil) return false;
        Entity leader = null;
        Vec3d goal = null;
        if ((combat == Combat.FOLLOW || combat == Combat.PROTECT) && !target.isEmpty()) {
            leader = findPlayer(client, target);
        }
        if (leader == null && resumeCommand.startsWith("follow player ")) {
            leader = findPlayer(client, resumeCommand.substring(14));
        }
        if (leader != null) {
            goal = leader.getEntityPos();
        } else if (resumeCommand.matches("goto -?\\d+ -?\\d+ -?\\d+")) {
            String[] p = resumeCommand.split(" ");
            goal = new Vec3d(Integer.parseInt(p[1]) + 0.5, Integer.parseInt(p[2]), Integer.parseInt(p[3]) + 0.5);
        }
        // верхи Baritone лише заважає керувати
        if (self.hasVehicle() && !resumeCommand.equals(rideOrder)) {
            BaritoneBridge.execute("stop");
            lastPath = "";
        }
        rideOrder = self.hasVehicle() ? resumeCommand : "";
        // поки тіки йдуть повз think(), лічильник часу все одно має рухатись
        if (!ride.tick(client, goal, leader)) return false;
        tick++;
        return true;
    }

    private void halt(MinecraftClient client) {
        driving = false;
        if (client.options == null) return;
        client.options.forwardKey.setPressed(false);
        client.options.leftKey.setPressed(false);
        client.options.rightKey.setPressed(false);
        client.options.jumpKey.setPressed(false);
        client.options.sprintKey.setPressed(false);
    }

    /**
     * Біжить прямо до видимої цілі без прокладання шляху, перестрибує блоки та ями.
     * @return false, якщо напряму не пройти (тоді працює Baritone)
     */
    private boolean drive(MinecraftClient client, ClientPlayerEntity self, Entity to, double stopAt) {
        double dx = to.getX() - self.getX();
        double dz = to.getZ() - self.getZ();
        double flat = Math.sqrt(dx * dx + dz * dz);
        if (flat > 24 || flat < 0.1 || Math.abs(to.getY() - self.getY()) > 1.6
                || !(to instanceof LivingEntity living && self.canSee(living))) return false;
        if (flat <= stopAt) return true;
        boolean jump = self.isTouchingWater() || self.horizontalCollision && self.isOnGround();
        if (self.isOnGround()) {
            if (lavaAt(client, self, dx / flat, dz / flat, 1) || !floorAt(client, self, dx / flat, dz / flat, 1)) {
                boolean landing = false;
                for (int ahead = 2; ahead <= 4; ahead++) {
                    landing |= floorAt(client, self, dx / flat, dz / flat, ahead)
                            && !lavaAt(client, self, dx / flat, dz / flat, ahead);
                }
                if (!landing) return false;
                // з місця далеко не стрибнути
                if (landing(client, self, dx / flat, dz / flat) > 2
                        && self.getVelocity().horizontalLengthSquared() < 0.03) return false;
                jump = true;
            }
        }
        if (!lastPath.isEmpty()) {
            BaritoneBridge.execute("stop");
            lastPath = "";
        }
        self.setYaw((float) Math.toDegrees(Math.atan2(-dx, dz)));
        client.options.forwardKey.setPressed(true);
        client.options.sprintKey.setPressed(true);
        client.options.jumpKey.setPressed(jump);
        self.setSprinting(true);
        driving = true;
        drove = true;
        return true;
    }

    private static net.minecraft.util.math.BlockPos ahead(ClientPlayerEntity self, double x, double z, int length) {
        return net.minecraft.util.math.BlockPos.ofFloored(self.getX() + x * length, self.getY() + 0.1,
                self.getZ() + z * length);
    }

    private static boolean floorAt(MinecraftClient client, ClientPlayerEntity self, double x, double z, int length) {
        var pos = ahead(self, x, z, length);
        for (int down = 0; down <= 2; down++) {
            var state = client.world.getBlockState(pos.down(down));
            if (!state.getCollisionShape(client.world, pos.down(down)).isEmpty()
                    || state.getFluidState().isOf(net.minecraft.fluid.Fluids.WATER)) return true;
        }
        return false;
    }

    private static boolean lavaAt(MinecraftClient client, ClientPlayerEntity self, double x, double z, int length) {
        var pos = ahead(self, x, z, length);
        for (int down = 0; down <= 2; down++) {
            if (client.world.getFluidState(pos.down(down)).isOf(net.minecraft.fluid.Fluids.LAVA)) return true;
        }
        return false;
    }

    /** Сервер відмовив у дії, поки бот копав: запам'ятовуємо приват і зупиняємось. */
    boolean serverMessage(MinecraftClient client, String text) {
        // відповідь на перевірку регіону
        if (regionUntil > 0) {
            if (!fromPlayer(client, text)) regionReply.add(net.minecraft.util.Formatting.strip(text));
            return false;
        }
        if (client.player == null || tick - brokeAt > 40 || !config.isDenial(text)) return false;
        config.found.add((int) Math.floor(client.player.getX()) + " " + (int) Math.floor(client.player.getZ()) + " 12");
        brokeAt = -10_000;
        stop();
        warn(client, "Тут приват, сервер не дає ламати. Зупиняюсь.");
        return true;
    }

    /** Гравці та істоти, з якими зараз воюємо. */
    private List<LivingEntity> enemies(MinecraftClient client, ClientPlayerEntity self) {
        foes.values().removeIf(until -> until < tick);
        List<LivingEntity> result = new ArrayList<>();
        for (Entity entity : client.world.getEntities()) {
            if (entity == self || !(entity instanceof LivingEntity living) || !living.isAlive()
                    || self.squaredDistanceTo(entity) > 32 * 32) continue;
            if (entity instanceof AbstractClientPlayerEntity player) {
                String name = player.getGameProfile().name();
                if (isFriend(name) || player.isCreative() || player.isSpectator()) continue;
                if (config.isEnemy(name) || foes.containsKey(entity.getUuid())) result.add(living);
            } else if (foes.containsKey(entity.getUuid())) {
                result.add(living);
            }
        }
        return result;
    }

    /** Хто вдарив мене, власника чи підопічного - той ворог. */
    private void noticeAttackers(MinecraftClient client, ClientPlayerEntity self) {
        if (!config.autoDefend) return;
        List<LivingEntity> victims = new ArrayList<>();
        victims.add(self);
        for (String name : new String[]{config.owner, combat == Combat.PROTECT ? target : ""}) {
            AbstractClientPlayerEntity player = name.isEmpty() ? null : findPlayer(client, name);
            if (player != null) victims.add(player);
        }
        for (LivingEntity victim : victims) {
            var source = victim.getRecentDamageSource();
            if (source == null || !(source.getAttacker() instanceof LivingEntity attacker) || attacker == self) continue;
            if (attacker instanceof AbstractClientPlayerEntity player && isFriend(player.getGameProfile().name())) continue;
            foes.put(attacker.getUuid(), tick + 600);
            if (victim == self && attacker instanceof AbstractClientPlayerEntity && tick - helpAt > 100) {
                helpAt = tick;
                JsonObject help = new JsonObject();
                help.addProperty("type", "help");
                help.addProperty("name", client.getSession().getUsername());
                help.addProperty("arg", attacker.getUuidAsString() + " " + self.getX() + " " + self.getY() + " " + self.getZ());
                BoryaControlClient.reply(help);
            }
        }
    }

    /** Оточили: біжимо зигзагом туди, де найдалі від ворогів і є підлога без лави. */
    private void evade(MinecraftClient client, ClientPlayerEntity self, List<LivingEntity> enemies) {
        interrupt(client);
        double bestScore = -1;
        double bestX = 0, bestZ = 0;
        for (int i = 0; i < 16; i++) {
            double angle = Math.PI * 2 * i / 16;
            double x = Math.cos(angle), z = Math.sin(angle);
            boolean safe = true;
            for (int step = 1; step <= 3; step++) {
                var pos = ahead(self, x, z, step);
                safe &= floorAt(client, self, x, z, step) && !lavaAt(client, self, x, z, step)
                        && client.world.getBlockState(pos.up()).getCollisionShape(client.world, pos.up()).isEmpty();
            }
            if (!safe) continue;
            Vec3d point = self.getEntityPos().add(x * 6, 0, z * 6);
            double score = enemies.stream().mapToDouble(e -> e.getEntityPos().distanceTo(point)).min().orElse(0);
            if (score > bestScore) {
                bestScore = score;
                bestX = x;
                bestZ = z;
            }
        }
        for (LivingEntity enemy : enemies) {
            if (!self.isUsingItem() && inReach(self, enemy) && self.getAttackCooldownProgress(0.0f) >= 1.0f) {
                client.interactionManager.attackEntity(self, enemy);
                self.swingHand(Hand.MAIN_HAND);
                break;
            }
        }
        if (bestScore < 0) return;
        double zigzag = (tick / 8 % 2 == 0 ? 0.25 : -0.25);
        self.setYaw((float) Math.toDegrees(Math.atan2(-bestX, bestZ) + zigzag));
        run(client, true);
    }

    private void run(MinecraftClient client, boolean jump) {
        client.options.forwardKey.setPressed(true);
        client.options.sprintKey.setPressed(true);
        client.options.jumpKey.setPressed(jump);
        client.player.setSprinting(true);
        driving = true;
        drove = true;
    }

    private static boolean lavaNear(MinecraftClient client, ClientPlayerEntity self) {
        for (var pos : net.minecraft.util.math.BlockPos.iterateOutwards(self.getBlockPos(), 4, 2, 4)) {
            if (client.world.getFluidState(pos).isOf(net.minecraft.fluid.Fluids.LAVA)) return true;
        }
        return false;
    }

    private boolean escapeLava(MinecraftClient client, ClientPlayerEntity self) {
        for (var pos : net.minecraft.util.math.BlockPos.iterateOutwards(self.getBlockPos(), 8, 4, 8)) {
            var state = client.world.getBlockState(pos);
            if (state.getCollisionShape(client.world, pos).isEmpty()
                    || !client.world.getBlockState(pos.up()).isAir()) continue;
            interrupt(client);
            self.setYaw((float) Math.toDegrees(Math.atan2(-(pos.getX() + 0.5 - self.getX()), pos.getZ() + 0.5 - self.getZ())));
            run(client, true);
            return true;
        }
        return false;
    }

    private void tpa(MinecraftClient client, String who) {
        if (!who.matches("[A-Za-z0-9_]{1,16}") || who.equalsIgnoreCase(client.getSession().getUsername())) return;
        release(client);
        BaritoneBridge.execute("stop");
        lastPath = "";
        interrupted = true;
        stillUntil = tick + 160;
        client.player.networkHandler.sendChatCommand("tpa " + who);
        if (who.equalsIgnoreCase(config.owner)) {
            JsonObject message = new JsonObject();
            message.addProperty("type", "tpa");
            message.addProperty("name", client.getSession().getUsername());
            BoryaControlClient.reply(message);
        }
    }

    /** «захисти мене», «тпа до мене», «борі стоп» від власника, друзів і клану. */
    void chat(MinecraftClient client, String sender, String text) {
        if (!config.chatOrders || manual || client.player == null || client.getNetworkHandler() == null
                || tick - chatAt < 60 || !config.fromClanChat(text)) return;
        text = net.minecraft.util.Formatting.strip(text);
        var line = CHAT_LINE.matcher(text);
        String lower = text.toLowerCase();
        if (line.find()) {
            if (sender == null) sender = line.group(1);
            lower = line.group(2).toLowerCase();
        }
        String wanted = wanted(lower);
        boolean protect = lower.matches("(?s).*(защити меня|захисти мене).*");
        boolean come = lower.matches("(?s).*(тпа ко мне|тпа до мене|тп ко мне|тп до мене|боря ко мне|боря до мене).*");
        boolean halt = lower.matches("(?s).*(боря стоп|бори стоп|борі стоп).*");
        boolean homeward = lower.matches("(?s).*(боря додому|боря домой|боря хом).*");
        boolean sit = lower.matches("(?s).*(боря сідай|боря сядай|боря садись).*");
        boolean off = lower.matches("(?s).*(боря злізь|боря злазь|боря слезь).*");
        if (!protect && !come && !halt && !sit && !off && !homeward && wanted == null) return;
        if (sender == null) {
            // серверний чат без автора: відправник - нік, що стоїть у рядку першим
            int first = Integer.MAX_VALUE;
            for (var entry : client.getNetworkHandler().getPlayerList()) {
                String name = entry.getProfile().name();
                int at = text.toLowerCase().indexOf(name.toLowerCase());
                if (at >= 0 && at < first) {
                    first = at;
                    sender = name;
                }
            }
        }
        if (sender == null || sender.equalsIgnoreCase(client.getSession().getUsername())) return;
        owner = config.owner;
        if (!sender.equalsIgnoreCase(config.owner) && !config.isTeammate(sender)) return;
        chatAt = tick;
        if (homeward) {
            homeAt = -10_000;
            goHome(client, "Наказ із чату");
            return;
        }
        if (sit || off) {
            ride.mount(sit);
            return;
        }
        if (wanted != null) {
            if (Gear.count(client.player, stack -> fits(stack, wanted)) < 0) return;
            requestFrom = sender;
            requestWhat = wanted;
            requestUntil = tick + 600;
            requestAt = 0;
            if (findPlayer(client, sender) == null) tpa(client, sender);
            return;
        }
        requestFrom = "";
        stop();
        if (halt) return;
        combat = Combat.PROTECT;
        target = sender;
        task = "захищає " + sender;
        if (come || findPlayer(client, sender) == null) tpa(client, sender);
    }

    private static final java.util.regex.Pattern CHAT_LINE =
            java.util.regex.Pattern.compile("([A-Za-z0-9_]{3,16})\\s*»\\s*(.*)");

    /** Що просять у чаті («дай хил»), або null. */
    private static String wanted(String said) {
        var match = java.util.regex.Pattern.compile("(?<!\\p{L})дай(?:те)?\\s+(?:мне\\s+|мені\\s+)?(\\p{L}+)").matcher(said);
        if (!match.find()) return null;
        String word = match.group(1);
        if (word.matches("хил|хіл|хп|hp|heal|зелье|зелья|зілля|зіля|лікування|лечилку")) return "heal";
        if (word.matches("силу|силка|сила")) return "strength";
        if (word.matches("скорость|швидкість|speed")) return "speed";
        if (word.matches("огнестойкость|вогнестійкість|огнестойку")) return "fire";
        if (word.matches("еду|їжу|їсти|поесть|покушать|жрать|хавку")) return "food";
        if (word.matches("тотем")) return "totem";
        if (word.matches("стрелы|стріли|стрел|стріл")) return "arrow";
        if (word.matches("яблоко|яблуко|гепл|геплу")) return "gapple";
        return null;
    }

    private static boolean fits(ItemStack stack, String what) {
        return switch (what) {
            case "food" -> stack.get(net.minecraft.component.DataComponentTypes.FOOD) != null
                    && !stack.isOf(Items.GOLDEN_APPLE) && !stack.isOf(Items.ENCHANTED_GOLDEN_APPLE)
                    && !stack.isOf(Items.ROTTEN_FLESH);
            case "totem" -> stack.isOf(Items.TOTEM_OF_UNDYING);
            case "arrow" -> stack.getItem() instanceof net.minecraft.item.ArrowItem;
            case "gapple" -> stack.isOf(Items.GOLDEN_APPLE);
            default -> {
                var contents = stack.get(net.minecraft.component.DataComponentTypes.POTION_CONTENTS);
                if (contents == null || !stack.isOf(Items.POTION) && !stack.isOf(Items.SPLASH_POTION)
                        && !stack.isOf(Items.LINGERING_POTION)) yield false;
                var effect = switch (what) {
                    case "strength" -> StatusEffects.STRENGTH;
                    case "speed" -> StatusEffects.SPEED;
                    case "fire" -> StatusEffects.FIRE_RESISTANCE;
                    default -> StatusEffects.INSTANT_HEALTH;
                };
                for (var instance : contents.getEffects()) {
                    if (instance.getEffectType().equals(effect)
                            || what.equals("heal") && instance.getEffectType().equals(StatusEffects.REGENERATION)) {
                        yield true;
                    }
                }
                yield false;
            }
        };
    }

    /** Несе прохане тому, хто написав у чаті, і кидає під ноги. */
    private boolean deliver(MinecraftClient client, ClientPlayerEntity self) {
        if (requestFrom.isEmpty() || tick < stillUntil) return false;
        if (tick > requestUntil) {
            requestFrom = "";
            return false;
        }
        var player = findPlayer(client, requestFrom);
        if (player == null) return false;
        interrupt(client);
        if (self.distanceTo(player) > 3 || !self.canSee(player)) {
            requestAt = 0;
            path("goto " + player.getBlockX() + " " + player.getBlockY() + " " + player.getBlockZ());
            return true;
        }
        if (!lastPath.isEmpty()) {
            BaritoneBridge.execute("stop");
            lastPath = "";
        }
        if (self.isUsingItem() || self.currentScreenHandler != self.playerScreenHandler) return true;
        look(self, player.getEntityPos().add(0, 0.4, 0));
        if (requestAt == 0) {
            requestAt = tick + 5;
        } else if (tick >= requestAt) {
            int left = requestWhat.equals("food") ? 8 : requestWhat.equals("arrow") ? 16 : 3;
            for (int i = 35; i >= 0 && left > 0; i--) {
                ItemStack stack = self.getInventory().getStack(i);
                if (!fits(stack, requestWhat)) continue;
                int count = Math.min(left, stack.getCount());
                for (int n = 0; n < count; n++) {
                    client.interactionManager.clickSlot(self.playerScreenHandler.syncId, i < 9 ? 36 + i : i, 0,
                            net.minecraft.screen.slot.SlotActionType.THROW, self);
                }
                left -= count;
            }
            requestFrom = "";
        }
        return true;
    }

    /** Один блок ламає Baritone: він сам вибирає інструмент і тримає копання. */
    private void digOne(net.minecraft.util.math.BlockPos pos) {
        terrain(true);
        String at = pos.getX() + " " + pos.getY() + " " + pos.getZ();
        BaritoneBridge.execute("sel clear");
        BaritoneBridge.execute("sel 1 " + at);
        BaritoneBridge.execute("sel 2 " + at);
        BaritoneBridge.execute("sel cleararea");
        lastPath = "";
    }

    /** Кружляємо навколо гравця, щоб по нас було важче влучити. */
    private void strafe(MinecraftClient client, ClientPlayerEntity self, double distance) {
        boolean left = (tick / 15 + self.getId()) % 2 == 0;
        var forward = self.getRotationVec(1.0f).multiply(1, 0, 1).normalize();
        var mate = crowding(client, self, 1.8);
        // відходимо в бік, протилежний сусідньому Борі
        if (mate != null) {
            left = (mate.getX() - self.getX()) * forward.z - (mate.getZ() - self.getZ()) * forward.x < 0;
        }
        double x = left ? forward.z : -forward.z;
        double z = left ? -forward.x : forward.x;
        if (!floorAt(client, self, x, z, 1) || lavaAt(client, self, x, z, 1)) left = !left;
        client.options.leftKey.setPressed(left);
        client.options.rightKey.setPressed(!left);
        client.options.forwardKey.setPressed(distance > 2.6);
        driving = true;
        drove = true;
    }

    /**
     * Baritone не ходить по воді з течією та деяких інших поверхнях. Якщо бот стоїть на місці,
     * хоча має кудись іти, ведемо його напряму.
     */
    private void unstick(MinecraftClient client, ClientPlayerEntity self) {
        Vec3d goal = goal(client, self);
        if (goal == null || self.isUsingItem() || self.currentScreenHandler != self.playerScreenHandler) {
            stuckFrom = null;
            walkUntil = 0;
            return;
        }
        double dx = goal.x - self.getX();
        double dz = goal.z - self.getZ();
        double flat = Math.sqrt(dx * dx + dz * dz);
        if (flat < 0.7 || flat > 32) {
            walkUntil = 0;
            return;
        }
        if (tick >= walkUntil) {
            if (stuckFrom == null || self.getEntityPos().distanceTo(stuckFrom) > 0.8) {
                stuckFrom = self.getEntityPos();
                stuckSince = tick;
                return;
            }
            if (tick - stuckSince < 20) return;
            walkUntil = tick + 30;
            stuckFrom = null;
        }
        double x = dx / flat, z = dz / flat;
        boolean jump = self.horizontalCollision || self.isTouchingWater();
        boolean edge = self.isOnGround() && (lavaAt(client, self, x, z, 1) || !floorAt(client, self, x, z, 1));
        int landing = edge ? landing(client, self, x, z) : 0;
        if (edge && landing == 0) {
            walkUntil = 0;
            return;
        }
        BaritoneBridge.execute("stop");
        lastPath = "goto " + MathHelper.floor(goal.x) + " " + MathHelper.floor(goal.y) + " " + MathHelper.floor(goal.z);
        self.setYaw((float) Math.toDegrees(Math.atan2(-dx, dz)));
        // для довгого стрибка потрібен розбіг: спершу відходимо назад
        if (edge && landing > 2 && self.getVelocity().horizontalLengthSquared() < 0.03) runupUntil = tick + 10;
        if (tick < runupUntil) {
            if (floorAt(client, self, -x, -z, 1) && !lavaAt(client, self, -x, -z, 1)) {
                client.options.backKey.setPressed(true);
                backing = true;
                walkUntil = tick + 30;
                driving = true;
                drove = true;
                return;
            }
            runupUntil = 0;
        }
        backing(client, false);
        if (edge || !self.isOnGround()) walkUntil = Math.max(walkUntil, tick + 10);
        run(client, jump || edge);
    }

    /** Відстань (2..4 блоки) до безпечної підлоги за лавою чи ямою, або 0. */
    private static int landing(MinecraftClient client, ClientPlayerEntity self, double x, double z) {
        for (int length = 2; length <= 4; length++) {
            if (floorAt(client, self, x, z, length) && !lavaAt(client, self, x, z, length)) return length;
        }
        return 0;
    }

    /** Куди бот зараз має йти, або null. */
    private Vec3d goal(MinecraftClient client, ClientPlayerEntity self) {
        String name = resumeCommand.startsWith("follow player ") ? resumeCommand.substring(14) : "";
        if (!name.isEmpty()) {
            var player = findPlayer(client, name);
            return player == null || self.distanceTo(player) < 4 ? null : player.getEntityPos();
        }
        String[] p = lastPath.split(" ");
        if (p.length != 4 || !p[0].equals("goto")) return null;
        try {
            return new Vec3d(Integer.parseInt(p[1]) + 0.5, Integer.parseInt(p[2]), Integer.parseInt(p[3]) + 0.5);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private double angle(MinecraftClient client) {
        String self = client.getSession().getUsername();
        int index = squad.indexOf(self);
        if (index < 0) return Math.floorMod(self.hashCode(), 360) * Math.PI / 180;
        return Math.PI * 2 * index / squad.size();
    }

    /** Радіус кола: чим більше ботів, тим ширше (приблизно 2 блоки між сусідами). */
    private double radius() {
        return Math.max(2.5, squad.size() * 2.0 / (Math.PI * 2));
    }

    private Vec3d spot(MinecraftClient client, Vec3d center) {
        double angle = angle(client);
        return center.add(Math.cos(angle) * radius(), 0, Math.sin(angle) * radius());
    }

    private static String gotoSpot(Vec3d spot) {
        return "goto " + MathHelper.floor(spot.x) + " " + MathHelper.floor(spot.y) + " " + MathHelper.floor(spot.z);
    }

    /** Інший бот, що стоїть ближче за вказану відстань. */
    private AbstractClientPlayerEntity crowding(MinecraftClient client, ClientPlayerEntity self, double near) {
        for (AbstractClientPlayerEntity player : client.world.getPlayers()) {
            if (player != self && self.distanceTo(player) < near
                    && squad.stream().anyMatch(player.getGameProfile().name()::equalsIgnoreCase)) {
                return player;
            }
        }
        return null;
    }

    /** Стоїть впритул до іншого бота без діла - відходить на крок. */
    private void separate(MinecraftClient client, ClientPlayerEntity self) {
        if (drove || chore != null || self.isUsingItem() || !self.isOnGround()
                || self.getVelocity().horizontalLengthSquared() > 0.003) return;
        var mate = crowding(client, self, 1.3);
        if (mate == null) return;
        double x = self.getX() - mate.getX(), z = self.getZ() - mate.getZ();
        double length = Math.sqrt(x * x + z * z);
        if (length < 0.05) {
            x = Math.cos(angle(client));
            z = Math.sin(angle(client));
            length = 1;
        }
        x /= length;
        z /= length;
        if (!floorAt(client, self, x, z, 1) || lavaAt(client, self, x, z, 1)) return;
        self.setYaw((float) Math.toDegrees(Math.atan2(-x, z)));
        client.options.forwardKey.setPressed(true);
        driving = true;
        drove = true;
    }

    /** Повертається до товариша, дивиться на нього і за кілька тіків кидає річ. */
    private boolean give(MinecraftClient client, ClientPlayerEntity self) {
        if (giveTo.isEmpty()) return false;
        var mate = findPlayer(client, giveTo);
        if (mate == null || self.distanceTo(mate) > 6 || !self.canSee(mate) || self.isUsingItem()
                || self.currentScreenHandler != self.playerScreenHandler) {
            giveTo = "";
            return false;
        }
        if (!lastPath.isEmpty()) {
            BaritoneBridge.execute("stop");
            lastPath = "";
        }
        look(self, mate.getEntityPos().add(0, 0.4, 0));
        if (giveAt == 0) {
            giveAt = tick + 5;
        } else if (tick >= giveAt) {
            Share.drop(client, giveWhat);
            JsonObject gave = new JsonObject();
            gave.addProperty("type", "gave");
            gave.addProperty("to", giveTo);
            BoryaControlClient.reply(gave);
            giveTo = "";
        }
        return true;
    }

    /** Підбирає те, що кинув товариш. */
    private boolean fetch(MinecraftClient client, ClientPlayerEntity self) {
        if (tick >= fetchUntil || self.getInventory().getEmptySlot() < 0) return false;
        Entity nearest = null;
        for (Entity entity : client.world.getEntities()) {
            if (entity instanceof net.minecraft.entity.ItemEntity && self.distanceTo(entity) < 7
                    && (nearest == null || self.squaredDistanceTo(entity) < self.squaredDistanceTo(nearest))) {
                nearest = entity;
            }
        }
        if (nearest == null) return false;
        path("goto " + nearest.getBlockX() + " " + nearest.getBlockY() + " " + nearest.getBlockZ());
        return true;
    }

    /** Короткий рівний шлях проходимо самі одразу, без прорахунку Baritone. */
    private boolean walkStraight(MinecraftClient client, String command) {
        ClientPlayerEntity self = client.player;
        String[] p = command.split(" ");
        if (self == null || p.length != 4 || !p[0].equals("goto") || self.isUsingItem() || !self.isOnGround()
                && !direct || self.currentScreenHandler != self.playerScreenHandler) return false;
        double dx = Integer.parseInt(p[1]) + 0.5 - self.getX();
        double dz = Integer.parseInt(p[3]) + 0.5 - self.getZ();
        double flat = Math.sqrt(dx * dx + dz * dz);
        if (flat > 24 || flat < 0.5 || Math.abs(Integer.parseInt(p[2]) - self.getY()) > 1.0
                || !clearWay(client, self, dx / flat, dz / flat, flat)) return false;
        if (!direct) BaritoneBridge.execute("stop");
        direct = true;
        lastPath = command;
        self.setYaw((float) Math.toDegrees(Math.atan2(-dx, dz)));
        run(client, false);
        if (flat < 4) {
            client.options.sprintKey.setPressed(false);
            self.setSprinting(false);
        }
        return true;
    }

    /** Чи є по прямій підлога без лави та вільне місце для тулуба. */
    private static boolean clearWay(MinecraftClient client, ClientPlayerEntity self, double x, double z, double length) {
        for (double at = 0.5; at <= length; at += 0.5) {
            for (double side = -0.3; side <= 0.3; side += 0.6) {
                var pos = net.minecraft.util.math.BlockPos.ofFloored(self.getX() + x * at - z * side,
                        self.getY() + 0.1, self.getZ() + z * at + x * side);
                if (!client.world.getBlockState(pos).getCollisionShape(client.world, pos).isEmpty()
                        || !client.world.getBlockState(pos.up()).getCollisionShape(client.world, pos.up()).isEmpty()
                        || client.world.getFluidState(pos).isOf(net.minecraft.fluid.Fluids.LAVA)) return false;
                var below = client.world.getBlockState(pos.down());
                if (below.getCollisionShape(client.world, pos.down()).isEmpty()
                        && !below.getFluidState().isOf(net.minecraft.fluid.Fluids.WATER)) return false;
            }
        }
        return true;
    }

    /** Результат заняття видно в головному клієнті, навіть якщо /msg вимкнено. */
    private void tell(MinecraftClient client, String text) {
        note = text;
        noteUntil = tick + 400;
        JsonObject message = new JsonObject();
        message.addProperty("type", "result");
        message.addProperty("text", client.getSession().getUsername() + ": " + text);
        BoryaControlClient.reply(message);
        announce(client, "loot", text);
    }

    private void think(MinecraftClient client) {
        ClientPlayerEntity self = client.player;
        if (self == null || client.world == null || client.interactionManager == null) return;
        if (manual) return;
        tick++;
        if (!self.isAlive()) {
            if (deadTicks++ == 0) {
                diedProtecting = combat == Combat.PROTECT;
                foes.clear();
                release(client);
                backing(client, false);
                BaritoneBridge.execute("stop");
                if (chore != null) chore.reset(client);
                lastPath = "";
                retreating = false;
                eating = false;
                lootAt = null;
                lastVictim = null;
                interrupted = true;
                announce(client, "danger", "Я загинув, відроджуюсь.");
            } else if (deadTicks % 40 == 0) {
                self.requestRespawn();
                client.setScreen(null);
            }
            return;
        }
        if (deadTicks > 0 && diedProtecting) {
            diedProtecting = false;
            tpa(client, target);
        } else if (deadTicks > 0 && config.autoHome) {
            homeAt = -10_000;
            deadTicks = 0;
            goHome(client, "Відродився");
            return;
        }
        deadTicks = 0;
        if (self.isInLava() && escapeLava(client, self)) return;
        if (client.interactionManager.isBreakingBlock()) brokeAt = tick;
        if (changesBlocks(resumeCommand) && config.isProtected(self.getX(), self.getZ())) {
            stop();
            warn(client, "Дійшов до привату, копання зупинено.");
        }

        noticeAttackers(client, self);
        List<LivingEntity> threats = new ArrayList<>();
        for (Entity entity : client.world.getEntities()) {
            if (hostile(entity) && self.squaredDistanceTo(entity) <= 256) threats.add((LivingEntity) entity);
        }
        List<LivingEntity> enemyList = enemies(client, self);
        for (LivingEntity enemy : enemyList) {
            if (!threats.contains(enemy)) threats.add(enemy);
        }
        float health = self.getHealth() + self.getAbsorptionAmount();
        int score = 0;
        LivingEntity nearest = null;
        LivingEntity shooter = null;
        for (LivingEntity mob : threats) {
            double distance = self.distanceTo(mob);
            boolean visible = self.canSee(mob);
            if (nearest == null || distance < self.distanceTo(nearest)) nearest = mob;
            if (!visible || mob instanceof AbstractClientPlayerEntity) {
                if (visible && mob.getMainHandStack().getItem() instanceof net.minecraft.item.RangedWeaponItem
                        && (shooter == null || distance < self.distanceTo(shooter))) shooter = mob;
                continue;
            }
            if (mob.getMaxHealth() > 60) score += 30;
            else if (mob instanceof CreeperEntity) score += distance < 7 ? 8 : 3;
            else if (mob instanceof RangedAttackMob) {
                score += 4;
                if (shooter == null || distance < self.distanceTo(shooter)) shooter = mob;
            } else if (distance < 8) score += 3;
        }
        float power = health + self.getArmor();
        danger = score == 0 ? "" : score >= power ? "висока" : score * 2 >= power ? "середня" : "низька";
        // гравців оцінюємо за їхньою бронею та зброєю
        List<LivingEntity> players = threats.stream().filter(e -> e instanceof AbstractClientPlayerEntity
                && self.distanceTo(e) < 16 && self.canSee(e)).toList();
        boolean hopeless = false;
        if (!players.isEmpty()) {
            double ratio = Threat.ratio(self, health, players);
            hopeless = ratio < 0.5;
            String level = ratio < 0.8 ? "висока" : ratio < 1.5 ? "середня" : "низька";
            if (!danger.equals("висока") && !(danger.equals("середня") && level.equals("низька"))) danger = level;
        }

        if (tick % 5 == 0) Gear.maintain(client, health <= config.retreatHp + 4 || danger.equals("висока"));
        if (paused) return;

        boolean threatened = nearest != null && (self.distanceTo(nearest) < 8 || shooter != null);
        boolean totem = self.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING);
        boolean supplies = hasHealing(self);
        if (!retreating && (threatened && (health <= config.retreatHp && !supplies || health <= 4 && !totem
                || hopeless && health <= 12 && !totem))) {
            if (config.autoHome && goHome(client, "Мало HP (" + Math.round(health) + ")")) return;
            retreating = true;
            interrupt(client);
            warn(client, "У мене мало HP (" + Math.round(health) + "), небезпека! Не можу продовжувати, відступаю. Бережися!");
        }
        if (retreating) {
            boolean safe = nearest == null || self.distanceTo(nearest) > 12;
            if (health >= config.retreatHp + 6 || supplies && health > 4) {
                retreating = false;
                release(client);
                warn(client, "Відновився, повертаюся до роботи.");
            } else {
                if (consume(client, self, nearest, health)) return;
                retreat(client, self, nearest, safe);
                return;
            }
        }

        long close = enemyList.stream().filter(e -> self.distanceTo(e) < 6).count();
        surrounded = close >= 3 || close >= 2 && health < 14;
        boolean consuming = consume(client, self, nearest, health);
        if (surrounded) {
            evade(client, self, enemyList);
            return;
        }
        if (consuming) return;

        Vec3d incoming = incoming(client, self, shooter);
        if (incoming != null && self.getOffHandStack().isOf(Items.SHIELD)) shieldUntil = tick + 15;
        if (tick < shieldUntil) {
            if (incoming != null) {
                if (!self.isBlocking() && self.isUsingItem() && self.getActiveHand() == Hand.MAIN_HAND) release(client);
                eating = false;
                look(self, incoming);
                block(client, self);
            }
            if (self.isBlocking() && (shooter == null || self.distanceTo(shooter) > 4)) return;
        }

        LivingEntity victim = choose(client, self, threats);
        if (victim != null) {
            interrupt(client);
            eating = false;
            announce(client, "fight", "Б'юся: " + victim.getName().getString());
            lastVictim = victim;
            fight(client, self, victim, shooter);
            return;
        }

        if (tick < stillUntil) return;
        if (rally != null && tick < rallyUntil && self.getEntityPos().distanceTo(rally) > radius() + 2) {
            interrupt(client);
            path(gotoSpot(spot(client, rally)));
            return;
        }
        boolean hungry = self.getHungerManager().getFoodLevel() < 15
                || self.getHealth() < 16 && self.getHungerManager().getFoodLevel() < 20;
        if ((hungry || eating) && (nearest == null || self.distanceTo(nearest) > 8) && eat(client, self, false)) return;
        if (interrupted) {
            interrupted = false;
            release(client);
            BaritoneBridge.execute("stop");
            lastPath = "";
            if (!resumeCommand.isEmpty()) {
                terrain(changesBlocks(resumeCommand));
                BaritoneBridge.execute(resumeCommand);
            }
        }
        if (afterKill(client, self)) return;
        if (deliver(client, self) || give(client, self) || fetch(client, self)) return;
        idle(client, self);
        unstick(client, self);
        separate(client, self);
    }

    /** Точка, звідки летить стріла або от-от вистрілить стрілець. */
    private Vec3d incoming(MinecraftClient client, ClientPlayerEntity self, LivingEntity shooter) {
        for (Entity entity : client.world.getEntities()) {
            if (!(entity instanceof net.minecraft.entity.projectile.PersistentProjectileEntity arrow)) continue;
            Vec3d velocity = arrow.getVelocity();
            Vec3d toSelf = self.getEyePos().subtract(arrow.getEntityPos());
            if (velocity.lengthSquared() > 0.25 && toSelf.lengthSquared() < 576
                    && velocity.normalize().dotProduct(toSelf.normalize()) > 0.9) {
                return arrow.getEntityPos();
            }
        }
        boolean drawing = shooter != null && shooter.isUsingItem() && self.distanceTo(shooter) > 4;
        return drawing ? shooter.getEyePos() : null;
    }

    private static boolean hasHealing(ClientPlayerEntity self) {
        return Gear.count(self, Items.GOLDEN_APPLE) >= 0 || Gear.count(self, Items.ENCHANTED_GOLDEN_APPLE) >= 0
                || Gear.healingPotion(self, true) >= 0 || Gear.healingPotion(self, false) >= 0;
    }

    /**
     * Їсть або п'є. Поки предмет використовується, бот не міняє слот і не б'є.
     * @return true, якщо цей тік зайнятий лікуванням
     */
    private boolean consume(MinecraftClient client, ClientPlayerEntity self, LivingEntity nearest, float health) {
        boolean close = nearest != null && self.distanceTo(nearest) < 6;
        if (eating) {
            if (self.isUsingItem() && self.getActiveHand() == Hand.MAIN_HAND) {
                client.options.useKey.setPressed(true);
                if (close && !surrounded) {
                    look(self, nearest.getEyePos());
                    backing(client, safeBehind(client, self));
                } else {
                    backing(client, false);
                }
                return true;
            }
            eating = false;
            backing(client, false);
            release(client);
            return false;
        }
        int food = self.getHungerManager().getFoodLevel();
        boolean boss = lastVictim != null && lastVictim.isAlive() && lastVictim.getMaxHealth() > 40;

        if (health <= 14 && tick - potionAt >= 40) {
            int splash = Gear.healingPotion(self, true);
            if (splash >= 0 && throwAtFeet(client, self, splash)) return true;
        }
        if (health <= 14) {
            int apple = Gear.count(self, Items.ENCHANTED_GOLDEN_APPLE);
            if (apple < 0 || health > 8) apple = Gear.count(self, Items.GOLDEN_APPLE);
            if (apple >= 0 && !self.hasStatusEffect(StatusEffects.REGENERATION)) return start(client, self, apple);
            int drink = Gear.healingPotion(self, false);
            if (drink >= 0 && tick - potionAt >= 40) return start(client, self, drink);
        }
        if (self.isOnFire() && !self.hasStatusEffect(StatusEffects.FIRE_RESISTANCE)
                && buff(client, self, StatusEffects.FIRE_RESISTANCE)) return true;
        if (lastVictim != null && lavaNear(client, self) && !self.hasStatusEffect(StatusEffects.FIRE_RESISTANCE)
                && buff(client, self, StatusEffects.FIRE_RESISTANCE)) return true;
        boolean serious = lastVictim != null && lastVictim.isAlive()
                && (boss || lastVictim instanceof AbstractClientPlayerEntity);
        if (serious) {
            if (!self.hasStatusEffect(StatusEffects.STRENGTH) && buff(client, self, StatusEffects.STRENGTH)) return true;
            if (!self.hasStatusEffect(StatusEffects.SPEED) && buff(client, self, StatusEffects.SPEED)) return true;
        }
        if ((food <= 14 || health < 16 && food < 20) && Gear.holdFood(client, false)) {
            return start(client, self, self.getInventory().getSelectedSlot());
        }
        return false;
    }

    private boolean buff(MinecraftClient client, ClientPlayerEntity self,
                         net.minecraft.registry.entry.RegistryEntry<net.minecraft.entity.effect.StatusEffect> effect) {
        if (tick - potionAt < 40) return false;
        int splash = Gear.potion(self, effect, true);
        if (splash >= 0 && throwAtFeet(client, self, splash)) return true;
        int drink = Gear.potion(self, effect, false);
        return drink >= 0 && start(client, self, drink);
    }

    private boolean throwAtFeet(MinecraftClient client, ClientPlayerEntity self, int index) {
        release(client);
        if (!Gear.hold(client, index)) return false;
        potionAt = tick;
        self.setPitch(90);
        client.interactionManager.interactItem(self, Hand.MAIN_HAND);
        return true;
    }

    private boolean start(MinecraftClient client, ClientPlayerEntity self, int index) {
        release(client);
        if (!Gear.hold(client, index)) return false;
        if (!lastPath.isEmpty()) {
            BaritoneBridge.execute("stop");
            lastPath = "";
        }
        interrupted = true;
        eating = true;
        potionAt = tick;
        client.options.useKey.setPressed(true);
        client.interactionManager.interactItem(self, Hand.MAIN_HAND);
        return true;
    }

    private void backing(MinecraftClient client, boolean on) {
        if (client.options == null || !on && !backing) return;
        backing = on;
        client.options.backKey.setPressed(on);
    }

    /** Чи є за спиною тверда підлога. */
    private static boolean safeBehind(MinecraftClient client, ClientPlayerEntity self) {
        Vec3d look = self.getRotationVec(1.0f).multiply(1, 0, 1).normalize();
        var behind = net.minecraft.util.math.BlockPos.ofFloored(self.getEntityPos().subtract(look.multiply(1.5)));
        var below = client.world.getBlockState(behind.down());
        return !below.isAir() && below.getFluidState().isEmpty();
    }

    /** Після перемоги: зібрати здобич і повернутися до власника або підопічного. */
    private boolean afterKill(MinecraftClient client, ClientPlayerEntity self) {
        if (lastVictim != null && !lastVictim.isAlive()) {
            lootAt = lastVictim.getEntityPos();
            lootUntil = tick + 160;
            returning = true;
            announce(client, "fight", "Переміг: " + lastVictim.getName().getString());
            lastVictim = null;
            if (combat == Combat.MARK || combat == Combat.ATTACK) {
                combat = Combat.PROTECT;
                target = owner;
                task = "повертається до " + owner;
            }
        }
        if (lootAt != null) {
            Entity drop = null;
            for (Entity entity : client.world.getEntities()) {
                if (entity instanceof net.minecraft.entity.ItemEntity && entity.getEntityPos().distanceTo(lootAt) < 8
                        && (drop == null || self.squaredDistanceTo(entity) < self.squaredDistanceTo(drop))) {
                    drop = entity;
                }
            }
            // предмети з'являються не одразу, тому трохи чекаємо
            if (tick < lootUntil && (drop != null || tick < lootUntil - 130)
                    && self.getInventory().getEmptySlot() >= 0) {
                if (drop != null) path("goto " + drop.getBlockX() + " " + drop.getBlockY() + " " + drop.getBlockZ());
                return true;
            }
            lootAt = null;
            lastPath = "";
        }
        if (returning) {
            returning = false;
            // копання, ферма тощо вже відновлені; інакше йдемо до власника
            if (combat == Combat.NONE && chore == null && resumeCommand.isEmpty()) {
                combat = Combat.FOLLOW;
                target = owner;
                task = "слідує за " + owner;
            }
        }
        return false;
    }

    /** Кого бити зараз, або null. */
    private LivingEntity choose(MinecraftClient client, ClientPlayerEntity self, List<LivingEntity> threats) {
        if (combat == Combat.ATTACK) {
            AbstractClientPlayerEntity player = findPlayer(client, target);
            if (player != null && player.isAlive() && !isFriend(target)) return player;
        }
        if (combat == Combat.MARK) {
            for (Entity entity : client.world.getEntities()) {
                if (entity.getUuid().equals(marked) && entity instanceof LivingEntity living && living.isAlive()) {
                    if (living instanceof AbstractClientPlayerEntity p && isFriend(p.getGameProfile().name())) break;
                    return living;
                }
            }
        }
        LivingEntity foe = null;
        for (LivingEntity enemy : enemies(client, self)) {
            if (foe == null || self.squaredDistanceTo(enemy) < self.squaredDistanceTo(foe)) foe = enemy;
        }
        if (foe != null) return foe;
        Entity ward = combat == Combat.PROTECT ? findPlayer(client, target) : null;
        LivingEntity best = null;
        for (LivingEntity mob : threats) {
            boolean wanted = self.canSee(mob) && (self.distanceTo(mob) < 6 || mob instanceof RangedAttackMob);
            if (ward != null && ward.distanceTo(mob) < 12) wanted = true;
            if (combat == Combat.ZONE && zone.squaredDistanceTo(mob.getEntityPos()) <= zoneRadius * zoneRadius) wanted = true;
            if (wanted && (best == null || self.squaredDistanceTo(mob) < self.squaredDistanceTo(best))) best = mob;
        }
        return best;
    }

    private void fight(MinecraftClient client, ClientPlayerEntity self, LivingEntity victim, LivingEntity shooter) {
        double distance = self.distanceTo(victim);
        boolean visible = self.canSee(victim);

        // крипера впритул не підпускаємо
        if (victim instanceof CreeperEntity && distance < 5 && !inReach(self, victim)) {
            flee(self, victim.getEntityPos(), 8);
            return;
        }
        if (visible && distance > 8 && distance < 40 && !friendInLine(client, self, victim) && Gear.holdRanged(client)) {
            if (!lastPath.isEmpty()) {
                BaritoneBridge.execute("stop");
                lastPath = "";
            }
            shoot(client, self, victim);
            return;
        }
        ItemStack main = self.getMainHandStack();
        if (main.isOf(Items.BOW) || main.isOf(Items.CROSSBOW)) release(client);
        boolean axe = config.weapon.equals("axe") || config.weapon.equals("auto") && victim.isBlocking();
        Gear.holdMelee(client, axe);

        boolean ready = self.getAttackCooldownProgress(0.0f) >= 1.0f;
        if (inReach(self, victim) && visible) {
            if (!lastPath.isEmpty()) {
                BaritoneBridge.execute("stop");
                lastPath = "";
            }
            // кожен третій удар з розбігу (відкидає), решта критичні
            boolean knock = hits % 3 == 2;
            boolean boss = !knock && (victim.getMaxHealth() > 40 || victim instanceof AbstractClientPlayerEntity);
            if (knock) self.setSprinting(true);
            if (boss && self.isOnGround() && self.getAttackCooldownProgress(0.0f) > 0.5f) {
                self.setSprinting(false);
                self.jump();
            }
            // по босу б'ємо в падінні: критичний удар
            if (boss && self.getVelocity().y > 0) ready = false;
            if (self.isUsingItem()) {
                release(client);
                return;
            }
            look(self, victim.getBoundingBox().getCenter());
            if (ready) {
                hits++;
                client.interactionManager.attackEntity(self, victim);
                self.swingHand(Hand.MAIN_HAND);
            }
            if (victim instanceof AbstractClientPlayerEntity) strafe(client, self, distance);
            return;
        }
        if (distance > 5 && squad.size() > 1) {
            // здалеку заходимо кожен зі свого боку
            double angle = angle(client);
            path(gotoSpot(victim.getEntityPos().add(Math.cos(angle) * 2.5, 0, Math.sin(angle) * 2.5)));
        } else if (!drive(client, self, victim, 2.0)) {
            path("goto " + victim.getBlockX() + " " + victim.getBlockY() + " " + victim.getBlockZ());
        }
        // здалеку стрілець - прикриваємося щитом і підходимо
        if (shooter != null && self.distanceTo(shooter) > 8) {
            look(self, shooter.getEyePos());
            block(client, self);
        } else if (self.isBlocking()) {
            release(client);
        }
    }

    private void retreat(MinecraftClient client, ClientPlayerEntity self, LivingEntity nearest, boolean safe) {
        if (safe) {
            if (!eat(client, self, true) && !lastPath.isEmpty()) lastPath = "";
            return;
        }
        eating = false;
        if (self.isUsingItem()) release(client);
        flee(self, nearest.getEntityPos(), 16);
        // відбиваємося на ходу
        Gear.holdMelee(client, config.weapon.equals("axe"));
        if (inReach(self, nearest) && self.getAttackCooldownProgress(0.0f) >= 1.0f) {
            look(self, nearest.getBoundingBox().getCenter());
            client.interactionManager.attackEntity(self, nearest);
            self.swingHand(Hand.MAIN_HAND);
        }
    }

    private void flee(ClientPlayerEntity self, Vec3d from, double length) {
        Vec3d away = self.getEntityPos().subtract(from).multiply(1, 0, 1);
        if (away.lengthSquared() < 0.01) away = new Vec3d(1, 0, 0);
        Vec3d point = self.getEntityPos().add(away.normalize().multiply(length));
        path("goto " + MathHelper.floor(point.x) + " " + MathHelper.floor(point.z));
    }

    /** Не частіше разу на секунду, щоб Baritone встигав прокласти шлях. */
    private void path(String command) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (walkStraight(client, command)) return;
        if (direct) {
            direct = false;
            lastPath = "";
        }
        if (!lastPath.isEmpty() && (tick - pathAt < 10 || command.equals(lastPath) && tick - pathAt < 40)) return;
        terrain(false);
        BaritoneBridge.execute(command);
        lastPath = command;
        pathAt = tick;
    }

    private void interrupt(MinecraftClient client) {
        if (interrupted) return;
        interrupted = true;
        release(client);
        if (chore != null) chore.reset(client);
        BaritoneBridge.execute("stop");
        lastPath = "";
    }

    /** Дії без ворогів: тримаємося підопічного або зони. */
    private void idle(MinecraftClient client, ClientPlayerEntity self) {
        if (self.isUsingItem()) release(client);
        if (chore == null && resumeCommand.startsWith("mine ") && self.getInventory().getEmptySlot() < 0
                && tick >= storeAt) {
            storeAt = tick + 2400;
            if (config.autoHome) goHome(client, "Інвентар повний");
            BaritoneBridge.execute("stop");
            lastPath = "";
            chore = new Chores(Chores.Kind.STORE, config, this::path, text -> announce(client, "loot", text));
        }
        if (chore != null) {
            if (tick < stillUntil) return;
            chore.tick(client);
            if (chore.done()) {
                chore = null;
                BaritoneBridge.execute("stop");
                // наступний крок лише тоді, коли попередній щось дав
                if (!plan.isEmpty() && have(client, made) > 0 && nextStep(client)) return;
                plan.clear();
                lastPath = "";
                // після авто-складання повертаємось копати
                if (resumeCommand.isEmpty()) {
                    task = "очікує";
                } else {
                    terrain(changesBlocks(resumeCommand));
                    BaritoneBridge.execute(resumeCommand);
                }
            }
            return;
        }
        if (combat == Combat.PROTECT || combat == Combat.ATTACK || combat == Combat.FOLLOW) {
            AbstractClientPlayerEntity player = findPlayer(client, target);
            if (player == null) path("follow player " + target);
            else {
                Vec3d spot = spot(client, player.getEntityPos());
                if (self.getEntityPos().distanceTo(spot) > 1.5
                        && !(self.distanceTo(player) > radius() + 8 && drive(client, self, player, radius() + 3))) {
                    path(gotoSpot(spot));
                }
            }
        } else if (combat == Combat.ZONE && self.getEntityPos().distanceTo(spot(client, zone)) > 1.5) {
            path(gotoSpot(spot(client, zone)));
        }
    }

    private boolean eat(MinecraftClient client, ClientPlayerEntity self, boolean hurt) {
        boolean full = !self.getHungerManager().isNotFull();
        if (!self.isUsingItem()) {
            eating = false;
            if (!Gear.holdFood(client, hurt)) return false;
            ItemStack food = self.getMainHandStack();
            if (full && !food.isOf(Items.GOLDEN_APPLE)) return false;
            if (!lastPath.isEmpty()) {
                BaritoneBridge.execute("stop");
                lastPath = "";
            }
            interrupted = true;
            eating = true;
            client.options.useKey.setPressed(true);
            client.interactionManager.interactItem(self, Hand.MAIN_HAND);
        }
        return eating;
    }

    private void block(MinecraftClient client, ClientPlayerEntity self) {
        if (self.isUsingItem() || !self.getOffHandStack().isOf(Items.SHIELD)) return;
        client.options.useKey.setPressed(true);
        client.interactionManager.interactItem(self, Hand.OFF_HAND);
    }

    private static void release(MinecraftClient client) {
        if (client.options != null) client.options.useKey.setPressed(false);
        if (client.player != null && client.interactionManager != null && client.player.isUsingItem()) {
            client.interactionManager.stopUsingItem(client.player);
        }
    }

    private void shoot(MinecraftClient client, ClientPlayerEntity self, LivingEntity victim) {
        ItemStack weapon = self.getMainHandStack();
        boolean crossbow = weapon.isOf(Items.CROSSBOW);
        aim(self, victim, crossbow ? 3.15 : 3.0);
        if (self.isUsingItem() && self.getActiveHand() == Hand.OFF_HAND) {
            release(client);
            return;
        }
        if (crossbow && CrossbowItem.isCharged(weapon)) {
            if (tick % 5 == 0) client.interactionManager.interactItem(self, Hand.MAIN_HAND);
        } else if (!self.isUsingItem()) {
            client.options.useKey.setPressed(true);
            client.interactionManager.interactItem(self, Hand.MAIN_HAND);
        } else if (self.getItemUseTime() >= (crossbow ? 27 : 22)) {
            release(client);
        }
    }

    /** Наводиться з урахуванням падіння стріли та руху цілі. */
    private static void aim(ClientPlayerEntity self, LivingEntity victim, double speed) {
        Vec3d eye = self.getEyePos();
        Vec3d point = victim.getBoundingBox().getCenter();
        double time = eye.distanceTo(point) / speed;
        point = point.add((victim.getX() - victim.lastX) * time, 0, (victim.getZ() - victim.lastZ) * time);
        double flat = Math.hypot(point.x - eye.x, point.z - eye.z);
        double height = point.y - eye.y;
        double low = -1.2;
        double high = 0.8;
        for (int i = 0; i < 20; i++) {
            double angle = (low + high) / 2;
            double x = 0, y = 0, vx = Math.cos(angle) * speed, vy = Math.sin(angle) * speed;
            for (int step = 0; step < 100 && x < flat; step++) {
                x += vx;
                y += vy;
                vx *= 0.99;
                vy = vy * 0.99 - 0.05;
            }
            if (y < height) low = angle;
            else high = angle;
        }
        self.setYaw((float) Math.toDegrees(Math.atan2(-(point.x - eye.x), point.z - eye.z)));
        self.setPitch((float) -Math.toDegrees(low));
    }

    private boolean friendInLine(MinecraftClient client, ClientPlayerEntity self, LivingEntity victim) {
        Vec3d start = self.getEyePos();
        Vec3d end = victim.getBoundingBox().getCenter();
        for (AbstractClientPlayerEntity player : client.world.getPlayers()) {
            if (player != self && player != victim && isFriend(player.getGameProfile().name())
                    && player.getBoundingBox().expand(0.8).raycast(start, end).isPresent()) return true;
        }
        return false;
    }

    /** Приватне повідомлення власнику та тому, кого бот захищає. */
    private void warn(MinecraftClient client, String text) {
        if (!config.say.contains("danger") || tick - warnedAt < 200) return;
        warnedAt = tick;
        List<String> names = new ArrayList<>();
        names.add(owner);
        if (combat == Combat.PROTECT && !target.equalsIgnoreCase(owner)) names.add(target);
        for (String name : names) whisper(client, name, text);
    }

    private void announce(MinecraftClient client, String topic, String text) {
        if (!config.say.contains(topic) || text.isEmpty() || tick - saidAt < 100) return;
        saidAt = tick;
        whisper(client, owner, text);
    }

    private static void whisper(MinecraftClient client, String name, String text) {
        if (client.player != null && name.matches("[A-Za-z0-9_]{1,16}")
                && !name.equalsIgnoreCase(client.getSession().getUsername())) {
            client.player.networkHandler.sendChatCommand("msg " + name + " " + text);
        }
    }

    private static boolean inReach(ClientPlayerEntity self, Entity entity) {
        Vec3d eye = self.getEyePos();
        Box box = entity.getBoundingBox();
        double dx = eye.x - MathHelper.clamp(eye.x, box.minX, box.maxX);
        double dy = eye.y - MathHelper.clamp(eye.y, box.minY, box.maxY);
        double dz = eye.z - MathHelper.clamp(eye.z, box.minZ, box.maxZ);
        return dx * dx + dy * dy + dz * dz <= REACH * REACH;
    }

    private static void look(ClientPlayerEntity self, Vec3d point) {
        Vec3d delta = point.subtract(self.getEyePos());
        double flat = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        self.setYaw((float) Math.toDegrees(Math.atan2(-delta.x, delta.z)));
        self.setPitch((float) -Math.toDegrees(Math.atan2(delta.y, flat)));
    }

    /** Зламані рудні блоки за статистикою сервера, або null, якщо ще невідомо. */
    private static int[] mined(MinecraftClient client) {
        if (client.player == null) return null;
        var handler = client.player.getStatHandler();
        net.minecraft.block.Block[][] ores = {
                {Blocks.IRON_ORE, Blocks.DEEPSLATE_IRON_ORE},
                {Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_DIAMOND_ORE},
                {Blocks.ANCIENT_DEBRIS}};
        int[] result = new int[3];
        for (int i = 0; i < 3; i++) {
            for (var block : ores[i]) result[i] += handler.getStat(Stats.MINED.getOrCreateStat(block));
        }
        return result;
    }

    /** Кожні 5 секунд просить статистику; перші отримані значення стають нулем. */
    private int[] minedSinceJoin(MinecraftClient client) {
        var connection = client.getNetworkHandler();
        if (connection == null || client.player == null) return null;
        if (connection != statsConnection) {
            statsConnection = connection;
            statsAge = 0;
            statsReady = false;
        }
        // status викликається кожні пів секунди
        if (statsAge % 10 == 0) {
            connection.sendPacket(new ClientStatusC2SPacket(ClientStatusC2SPacket.Mode.REQUEST_STATS));
        }
        statsAge++;
        int[] now = mined(client);
        if (!statsReady) {
            if (statsAge < 10) return null;
            System.arraycopy(now, 0, minedBase, 0, 3);
            statsReady = true;
        }
        for (int i = 0; i < 3; i++) now[i] = Math.max(0, now[i] - minedBase[i]);
        return now;
    }

    JsonObject status(MinecraftClient client) {
        String text = manual ? "ручне керування" : paused ? "пауза" : retreating ? "ВІДСТУПАЄ" : task;
        if (!danger.isEmpty()) text += " | небезпека " + danger;
        JsonObject status = new JsonObject();
        status.addProperty("type", "status");
        status.addProperty("name", client.getSession().getUsername());
        status.addProperty("hp", client.player == null ? "-" : String.valueOf(Math.round(client.player.getHealth())));
        if (tick < noteUntil) text += " | " + note;
        status.addProperty("task", text);
        boolean busy = manual || retreating || lastVictim != null && lastVictim.isAlive();
        if (client.player != null && client.player.isAlive() && !busy) {
            var need = new com.google.gson.JsonArray();
            Share.needs(client.player).forEach(need::add);
            status.add("need", need);
            var spare = new com.google.gson.JsonArray();
            Share.spare(client.player).forEach(spare::add);
            status.add("spare", spare);
        }
        int[] ores = minedSinceJoin(client);
        if (ores != null) {
            var array = new com.google.gson.JsonArray();
            for (int value : ores) array.add(value);
            status.add("mined", array);
        }
        return status;
    }
}
