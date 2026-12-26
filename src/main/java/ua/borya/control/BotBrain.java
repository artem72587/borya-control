package ua.borya.control;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.mob.EndermanEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.mob.ZombifiedPiglinEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/** Виконання команд на боці BOT. */
final class BotBrain {
    private enum Combat { NONE, ATTACK, PROTECT }

    private static final double REACH = 3.0;

    private final Config config;
    private Combat combat = Combat.NONE;
    private String target = "";
    private String owner = "";
    private String task = "очікує";
    private boolean paused;

    BotBrain(Config config) {
        this.config = config;
    }

    boolean isBusy() {
        return combat != Combat.NONE || !task.equals("очікує");
    }

    void stop() {
        combat = Combat.NONE;
        paused = false;
        task = "очікує";
        BaritoneBridge.execute("stop");
    }

    String handle(MinecraftClient client, JsonObject message) {
        String type = message.get("type").getAsString();
        String arg = message.get("arg").getAsString().strip();
        owner = message.get("owner").getAsString();
        config.teammates.clear();
        for (JsonElement name : message.getAsJsonArray("team")) config.teammates.add(name.getAsString());

        if (type.equals("team")) return "";
        if (type.equals("focus")) {
            stop();
            long window = client.getWindow().getHandle();
            org.lwjgl.glfw.GLFW.glfwIconifyWindow(window);
            org.lwjgl.glfw.GLFW.glfwRestoreWindow(window);
            org.lwjgl.glfw.GLFW.glfwFocusWindow(window);
            return "Вікно " + client.getSession().getUsername() + " відкрито";
        }
        if (type.equals("stop")) {
            stop();
            return "Зупинено";
        }
        if (client.player == null || client.world == null) return "Бот не у світі";

        return switch (type) {
            case "attack" -> {
                if (arg.isEmpty()) yield "Не вказано гравця";
                if (isFriend(arg)) yield arg + " у тімейтах або власник, не атакую";
                yield startCombat(Combat.ATTACK, arg, "атакує " + arg);
            }
            case "protect" -> {
                String who = arg.isEmpty() ? owner : arg;
                yield startCombat(Combat.PROTECT, who, "захищає " + who);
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
                yield error.isEmpty() ? "Пауза" : error;
            }
            case "resume" -> {
                String error = BaritoneBridge.execute("resume");
                paused = false;
                yield error.isEmpty() ? "Продовжує" : error;
            }
            case "raw" -> {
                combat = Combat.NONE;
                String error = BaritoneBridge.execute(arg);
                if (error.isEmpty()) task = arg;
                yield error.isEmpty() ? "Виконано: " + arg : error;
            }
            default -> "Невідома команда: " + type;
        };
    }

    private String run(String command, String newTask) {
        combat = Combat.NONE;
        paused = false;
        BaritoneBridge.execute("stop");
        String error = BaritoneBridge.execute(command);
        task = error.isEmpty() ? newTask : "очікує";
        return error.isEmpty() ? "Бот " + newTask : error;
    }

    private String startCombat(Combat mode, String name, String newTask) {
        String result = run("follow player " + name, newTask);
        if (task.equals(newTask)) {
            combat = mode;
            target = name;
        }
        return result;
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

    void tick(MinecraftClient client) {
        ClientPlayerEntity self = client.player;
        if (combat == Combat.NONE || paused || self == null || client.world == null
                || client.interactionManager == null || !self.isAlive()) return;
        if (self.getAttackCooldownProgress(0.0f) < 1.0f) return;

        Entity victim = null;
        if (combat == Combat.ATTACK) {
            AbstractClientPlayerEntity player = findPlayer(client, target);
            if (player != null && !isFriend(target) && player.isAlive() && inReach(self, player)) victim = player;
        } else {
            double best = Double.MAX_VALUE;
            for (Entity entity : client.world.getEntities()) {
                if (!(entity instanceof Monster) || entity instanceof EndermanEntity
                        || entity instanceof ZombifiedPiglinEntity) continue;
                double distance = self.squaredDistanceTo(entity);
                if (entity.isAlive() && distance < best && inReach(self, entity)) {
                    best = distance;
                    victim = entity;
                }
            }
        }
        if (victim == null || !self.canSee(victim)) return;

        look(self, victim);
        client.interactionManager.attackEntity(self, victim);
        self.swingHand(Hand.MAIN_HAND);
    }

    private static boolean inReach(ClientPlayerEntity self, Entity entity) {
        Vec3d eye = self.getEyePos();
        Box box = entity.getBoundingBox();
        double dx = eye.x - MathHelper.clamp(eye.x, box.minX, box.maxX);
        double dy = eye.y - MathHelper.clamp(eye.y, box.minY, box.maxY);
        double dz = eye.z - MathHelper.clamp(eye.z, box.minZ, box.maxZ);
        return dx * dx + dy * dy + dz * dz <= REACH * REACH;
    }

    private static void look(ClientPlayerEntity self, Entity entity) {
        Vec3d delta = entity.getBoundingBox().getCenter().subtract(self.getEyePos());
        double flat = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        self.setYaw((float) Math.toDegrees(Math.atan2(-delta.x, delta.z)));
        self.setPitch((float) -Math.toDegrees(Math.atan2(delta.y, flat)));
    }

    JsonObject status(MinecraftClient client) {
        JsonObject status = new JsonObject();
        status.addProperty("type", "status");
        status.addProperty("name", client.getSession().getUsername());
        status.addProperty("hp", client.player == null ? "-" : String.valueOf(Math.round(client.player.getHealth())));
        status.addProperty("task", paused ? "пауза" : task);
        return status;
    }
}
