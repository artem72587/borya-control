package ua.borya.control;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.Vec3d;

import java.lang.reflect.Field;

/**
 * Підключає {@link Crouch} до бота. Має стояти в fabric.mod.json після BoryaControlClient,
 * щоб виконуватися після тіку BotBrain. Стан читається через reflection.
 */
public final class CrouchHook implements ClientModInitializer {
    private boolean active;
    private boolean broken;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(MinecraftClient client) {
        if (broken || client.options == null) return;
        try {
            Object brain = field(BoryaControlClient.class, "brain").get(null);
            boolean now = brain != null && steer(client, brain);
            if (!now && active) {
                client.options.sneakKey.setPressed(false);
                if (brain == null || !flag(brain, "drove")) client.options.forwardKey.setPressed(false);
            }
            active = now;
        } catch (ReflectiveOperationException e) {
            broken = true;
            client.options.sneakKey.setPressed(false);
            System.err.println("Borya Control: присідання вимкнено: " + e);
        }
    }

    private boolean steer(MinecraftClient client, Object brain) throws ReflectiveOperationException {
        ClientPlayerEntity self = client.player;
        if (self == null || client.world == null || !self.isAlive() || self.isUsingItem()
                || BoryaControlClient.config.mode != Config.Mode.BOT
                || flag(brain, "manual") || flag(brain, "paused") || flag(brain, "retreating")
                || flag(brain, "eating") || value(brain, "chore") != null) return false;
        Vec3d to = goal(client, brain);
        if (to == null || !Crouch.steer(client, self, to)) return false;
        String resume = (String) value(brain, "resumeCommand");
        BaritoneBridge.execute("stop");
        // щоб BotBrain не прокладав шлях заново кожного тіку
        field(BotBrain.class, "lastPath").set(brain, "crouch");
        field(BotBrain.class, "pathAt").set(brain, value(brain, "tick"));
        if (!resume.isEmpty()) field(BotBrain.class, "interrupted").set(brain, true);
        return true;
    }

    /** Гравець, за яким йде бот, або точка команди goto; інакше null. */
    private Vec3d goal(MinecraftClient client, Object brain) throws ReflectiveOperationException {
        String combat = String.valueOf(value(brain, "combat"));
        if (combat.equals("FOLLOW") || combat.equals("PROTECT") || combat.equals("ATTACK")) {
            String target = (String) value(brain, "target");
            for (AbstractClientPlayerEntity player : client.world.getPlayers()) {
                if (player.getGameProfile().name().equalsIgnoreCase(target)) return player.getEntityPos();
            }
            return null;
        }
        String[] p = ((String) value(brain, "resumeCommand")).split(" ");
        if (p.length != 4 || !p[0].equals("goto")) return null;
        try {
            return new Vec3d(Integer.parseInt(p[1]) + 0.5, Integer.parseInt(p[2]), Integer.parseInt(p[3]) + 0.5);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static Object value(Object brain, String name) throws ReflectiveOperationException {
        return field(BotBrain.class, name).get(brain);
    }

    private static boolean flag(Object brain, String name) throws ReflectiveOperationException {
        return (boolean) value(brain, name);
    }
}
