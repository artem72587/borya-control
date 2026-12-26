package ua.borya.control;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.RangedAttackMob;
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
    private enum Combat { NONE, ATTACK, PROTECT, ZONE, MARK }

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
        if (chore != null) chore.reset(MinecraftClient.getInstance());
        chore = null;
        release(MinecraftClient.getInstance());
        BaritoneBridge.execute("stop");
    }

    String handle(MinecraftClient client, JsonObject message) {
        String type = message.get("type").getAsString();
        String arg = message.get("arg").getAsString().strip();
        owner = message.get("owner").getAsString();
        config.teammates.clear();
        for (JsonElement name : message.getAsJsonArray("team")) config.teammates.add(name.getAsString());

        config.say.clear();
        for (JsonElement topic : message.getAsJsonArray("say")) config.say.add(topic.getAsString());
        config.sellCommand = message.get("sellCommand").getAsString();
        config.sellSlots = message.get("sellSlots").getAsString();
        config.autoSell = message.get("autoSell").getAsBoolean();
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
        manual = false;
        if (type.equals("stop")) {
            stop();
            return "Зупинено";
        }
        if (client.player == null || client.world == null) return "Бот не у світі";

        String result = switch (type) {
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
            case "follow" -> run("follow player " + arg, "слідує за " + arg);
            case "goto_player" -> {
                AbstractClientPlayerEntity player = findPlayer(client, arg);
                if (player == null) yield "Бот не бачить гравця " + arg;
                yield run("goto " + player.getBlockX() + " " + player.getBlockY() + " " + player.getBlockZ(),
                        "іде до " + arg);
            }
            case "mine" -> run("mine " + arg, "добуває " + arg);
            case "goto" -> run("goto " + arg, "іде до " + arg);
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
        chore = new Chores(kind, config, this::path, text -> announce(client, "loot", text));
        task = newTask;
        return "Бот " + newTask;
    }

    private String run(String command, String newTask) {
        stop();
        String error = BaritoneBridge.execute(command);
        if (!error.isEmpty()) return error;
        task = newTask;
        resumeCommand = command;
        return "Бот " + newTask;
    }

    private boolean isFriend(String name) {
        return name.equalsIgnoreCase(owner) || config.isTeammate(name);
    }

    private static AbstractClientPlayerEntity findPlayer(MinecraftClient client, String name) {
        for (AbstractClientPlayerEntity player : client.world.getPlayers()) {
            if (player.getGameProfile().getName().equalsIgnoreCase(name)) return player;
        }
        return null;
    }

    private static boolean hostile(Entity entity) {
        return entity instanceof Monster && entity instanceof LivingEntity living && living.isAlive()
                && !(entity instanceof EndermanEntity) && !(entity instanceof ZombifiedPiglinEntity);
    }

    void tick(MinecraftClient client) {
        ClientPlayerEntity self = client.player;
        if (self == null || client.world == null || client.interactionManager == null) return;
        if (!self.isAlive()) {
            if (isBusy()) stop();
            return;
        }
        if (manual) return;
        tick++;

        List<LivingEntity> threats = new ArrayList<>();
        for (Entity entity : client.world.getEntities()) {
            if (hostile(entity) && self.squaredDistanceTo(entity) <= 256) threats.add((LivingEntity) entity);
        }
        float health = self.getHealth() + self.getAbsorptionAmount();
        int score = 0;
        LivingEntity nearest = null;
        LivingEntity shooter = null;
        for (LivingEntity mob : threats) {
            double distance = self.distanceTo(mob);
            boolean visible = self.canSee(mob);
            if (nearest == null || distance < self.distanceTo(nearest)) nearest = mob;
            if (!visible) continue;
            if (mob.getMaxHealth() > 60) score += 30;
            else if (mob instanceof CreeperEntity) score += distance < 7 ? 8 : 3;
            else if (mob instanceof RangedAttackMob) {
                score += 4;
                if (shooter == null || distance < self.distanceTo(shooter)) shooter = mob;
            } else if (distance < 8) score += 3;
        }
        float power = health + self.getArmor();
        danger = score == 0 ? "" : score >= power ? "висока" : score * 2 >= power ? "середня" : "низька";

        if (tick % 5 == 0) Gear.maintain(client, health <= config.retreatHp + 4 || danger.equals("висока"));
        if (paused) return;

        boolean threatened = nearest != null && (self.distanceTo(nearest) < 8 || shooter != null);
        if (!retreating && (health <= config.retreatHp && (threatened || isBusy()) || danger.equals("висока"))) {
            retreating = true;
            interrupt(client);
            warn(client, "У мене мало HP (" + Math.round(health) + "), небезпека! Не можу продовжувати, відступаю. Бережися!");
        }
        if (retreating) {
            boolean safe = nearest == null || self.distanceTo(nearest) > 12;
            if (health >= config.retreatHp + 6 && !danger.equals("висока")) {
                retreating = false;
                release(client);
                warn(client, "Відновився, повертаюся до роботи.");
            } else {
                retreat(client, self, nearest, safe);
                return;
            }
        }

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
            if (heal(client, self)) return;
            fight(client, self, victim, shooter);
            return;
        }

        if (heal(client, self)) return;
        boolean hungry = self.getHungerManager().getFoodLevel() < 15
                || self.getHealth() < 16 && self.getHungerManager().getFoodLevel() < 20;
        if ((hungry || eating) && (nearest == null || self.distanceTo(nearest) > 8) && eat(client, self, false)) return;
        if (interrupted) {
            interrupted = false;
            release(client);
            BaritoneBridge.execute("stop");
            lastPath = "";
            if (!resumeCommand.isEmpty()) BaritoneBridge.execute(resumeCommand);
        }
        idle(client, self);
    }

    /** Точка, звідки летить стріла або от-от вистрілить стрілець. */
    private Vec3d incoming(MinecraftClient client, ClientPlayerEntity self, LivingEntity shooter) {
        for (Entity entity : client.world.getEntities()) {
            if (!(entity instanceof net.minecraft.entity.projectile.PersistentProjectileEntity arrow)) continue;
            Vec3d velocity = arrow.getVelocity();
            Vec3d toSelf = self.getEyePos().subtract(arrow.getPos());
            if (velocity.lengthSquared() > 0.25 && toSelf.lengthSquared() < 576
                    && velocity.normalize().dotProduct(toSelf.normalize()) > 0.9) {
                return arrow.getPos();
            }
        }
        boolean drawing = shooter != null && shooter.isUsingItem() && self.distanceTo(shooter) > 4;
        return drawing ? shooter.getEyePos() : null;
    }

    /** Зілля: вибухове під ноги або випити звичайне. */
    private boolean heal(MinecraftClient client, ClientPlayerEntity self) {
        if (self.getHealth() > 12 || tick - potionAt < 100 || self.isUsingItem()) return false;
        int splash = Gear.healingPotion(self, true);
        if (splash >= 0 && Gear.hold(client, splash)) {
            potionAt = tick;
            self.setPitch(90);
            client.interactionManager.interactItem(self, Hand.MAIN_HAND);
            return true;
        }
        int drink = Gear.healingPotion(self, false);
        if (drink >= 0 && Gear.hold(client, drink)) {
            potionAt = tick;
            eating = true;
            interrupted = true;
            client.options.useKey.setPressed(true);
            client.interactionManager.interactItem(self, Hand.MAIN_HAND);
            return true;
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
                    if (living instanceof AbstractClientPlayerEntity p && isFriend(p.getGameProfile().getName())) break;
                    return living;
                }
            }
        }
        Entity ward = combat == Combat.PROTECT ? findPlayer(client, target) : null;
        LivingEntity best = null;
        for (LivingEntity mob : threats) {
            boolean wanted = self.canSee(mob) && (self.distanceTo(mob) < 6 || mob instanceof RangedAttackMob);
            if (ward != null && ward.distanceTo(mob) < 12) wanted = true;
            if (combat == Combat.ZONE && zone.squaredDistanceTo(mob.getPos()) <= zoneRadius * zoneRadius) wanted = true;
            if (wanted && (best == null || self.squaredDistanceTo(mob) < self.squaredDistanceTo(best))) best = mob;
        }
        return best;
    }

    private void fight(MinecraftClient client, ClientPlayerEntity self, LivingEntity victim, LivingEntity shooter) {
        double distance = self.distanceTo(victim);
        boolean visible = self.canSee(victim);

        // крипера впритул не підпускаємо
        if (victim instanceof CreeperEntity && distance < 5 && !inReach(self, victim)) {
            flee(self, victim.getPos(), 8);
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
        Gear.holdMelee(client);

        boolean ready = self.getAttackCooldownProgress(0.0f) >= 1.0f;
        if (inReach(self, victim) && visible) {
            if (self.isBlocking() || self.isUsingItem()) {
                if (ready) release(client);
                return;
            }
            look(self, victim.getBoundingBox().getCenter());
            if (ready) {
                client.interactionManager.attackEntity(self, victim);
                self.swingHand(Hand.MAIN_HAND);
            } else {
                block(client, self);
            }
            return;
        }
        path("goto " + victim.getBlockX() + " " + victim.getBlockY() + " " + victim.getBlockZ());
        // здалеку стрілець - прикриваємося щитом і підходимо
        if (shooter != null && self.distanceTo(shooter) > 4) {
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
        flee(self, nearest.getPos(), 16);
        // відбиваємося на ходу
        Gear.holdMelee(client);
        if (inReach(self, nearest) && self.getAttackCooldownProgress(0.0f) >= 1.0f) {
            look(self, nearest.getBoundingBox().getCenter());
            client.interactionManager.attackEntity(self, nearest);
            self.swingHand(Hand.MAIN_HAND);
        }
    }

    private void flee(ClientPlayerEntity self, Vec3d from, double length) {
        Vec3d away = self.getPos().subtract(from).multiply(1, 0, 1);
        if (away.lengthSquared() < 0.01) away = new Vec3d(1, 0, 0);
        Vec3d point = self.getPos().add(away.normalize().multiply(length));
        path("goto " + MathHelper.floor(point.x) + " " + MathHelper.floor(point.z));
    }

    /** Не частіше разу на секунду, щоб Baritone встигав прокласти шлях. */
    private void path(String command) {
        if (!lastPath.isEmpty() && (tick - pathAt < 20 || command.equals(lastPath) && tick - pathAt < 100)) return;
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
        if (chore != null) {
            chore.tick(client);
            if (chore.done()) {
                chore = null;
                task = "очікує";
                BaritoneBridge.execute("stop");
            }
            return;
        }
        if (combat == Combat.PROTECT || combat == Combat.ATTACK) {
            AbstractClientPlayerEntity player = findPlayer(client, target);
            if (player == null) path("follow player " + target);
            else if (self.distanceTo(player) > 4) {
                path("goto " + player.getBlockX() + " " + player.getBlockY() + " " + player.getBlockZ());
            }
        } else if (combat == Combat.ZONE && self.getPos().distanceTo(zone) > Math.min(zoneRadius, 4)) {
            path("goto " + MathHelper.floor(zone.x) + " " + MathHelper.floor(zone.y) + " " + MathHelper.floor(zone.z));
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
        point = point.add((victim.getX() - victim.prevX) * time, 0, (victim.getZ() - victim.prevZ) * time);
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
            if (player != self && player != victim && isFriend(player.getGameProfile().getName())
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

    JsonObject status(MinecraftClient client) {
        String text = manual ? "ручне керування" : paused ? "пауза" : retreating ? "ВІДСТУПАЄ" : task;
        if (!danger.isEmpty()) text += " | небезпека " + danger;
        JsonObject status = new JsonObject();
        status.addProperty("type", "status");
        status.addProperty("name", client.getSession().getUsername());
        status.addProperty("hp", client.player == null ? "-" : String.valueOf(Math.round(client.player.getHealth())));
        status.addProperty("task", text);
        return status;
    }
}
