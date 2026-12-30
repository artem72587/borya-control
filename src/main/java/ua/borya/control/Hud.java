package ua.borya.control;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

/** Список ботів у лівому верхньому куті та рамка виділеної ділянки. */
final class Hud {
    private static int ticks;

    private Hud() {}

    static void register() {
        HudElementRegistry.addLast(Identifier.of("borya_control", "bots"), (context, counter) -> draw(context));
    }

    private static void draw(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        Config config = BoryaControlClient.config;
        if (!config.hud || config.mode != Config.Mode.CONTROLLER || client.currentScreen != null
                || client.options.hudHidden || client.getDebugHud().shouldShowDebugHud()) return;
        BoryaControlClient.dropStale();
        var bots = BoryaControlClient.bots;
        if (bots.isEmpty()) return;
        var text = client.textRenderer;
        int y = 4;
        int shown = 0;
        for (var entry : bots.entrySet()) {
            if (shown++ >= 20 || y > context.getScaledWindowHeight() - 60) break;
            var bot = entry.getValue();
            String head = entry.getKey() + " ";
            String hp = bot.hp() + " HP";
            String task = "  " + bot.task();
            int health;
            try {
                health = Integer.parseInt(bot.hp());
            } catch (NumberFormatException e) {
                health = 20;
            }
            int color = health <= 6 ? 0xFFFF5555 : health <= 12 ? 0xFFFFFF55 : 0xFF55FF55;
            int x = 4;
            context.fill(2, y - 1, 6 + text.getWidth(head + hp + task), y + 9, 0x80000000);
            context.drawTextWithShadow(text, head, x, y, 0xFFFFFFFF);
            x += text.getWidth(head);
            context.drawTextWithShadow(text, hp, x, y, color);
            x += text.getWidth(hp);
            context.drawTextWithShadow(text, task, x, y, 0xFFAAAAAA);
            y += 10;
        }
    }

    /** Частинки вздовж 12 ребер виділеної ділянки (або на першому куті). */
    static void outline(MinecraftClient client) {
        if (++ticks % 10 != 0 || client.world == null || client.player == null || Recorder.corner1 == null) return;
        BlockPos a = Recorder.corner1;
        BlockPos b = Recorder.corner2 == null ? a : Recorder.corner2;
        BlockPos min = BlockPos.min(a, b), max = BlockPos.max(a, b);
        double[] x = {min.getX(), max.getX() + 1}, y = {min.getY(), max.getY() + 1}, z = {min.getZ(), max.getZ() + 1};
        for (int i = 0; i < 2; i++) {
            for (int j = 0; j < 2; j++) {
                line(client, x[0], y[i], z[j], x[1], y[i], z[j]);
                line(client, x[i], y[0], z[j], x[i], y[1], z[j]);
                line(client, x[i], y[j], z[0], x[i], y[j], z[1]);
            }
        }
    }

    static void box(MinecraftClient client, double x1, double y1, double z1, double x2, double y2, double z2) {
        double[] x = {x1, x2}, y = {y1, y2}, z = {z1, z2};
        for (int i = 0; i < 2; i++) {
            for (int j = 0; j < 2; j++) {
                line(client, x[0], y[i], z[j], x[1], y[i], z[j]);
                line(client, x[i], y[0], z[j], x[i], y[1], z[j]);
                line(client, x[i], y[j], z[0], x[i], y[j], z[1]);
            }
        }
    }

    private static void line(MinecraftClient client, double x1, double y1, double z1, double x2, double y2, double z2) {
        double length = Math.abs(x2 - x1) + Math.abs(y2 - y1) + Math.abs(z2 - z1);
        int points = (int) Math.min(64, Math.max(1, length));
        for (int i = 0; i <= points; i++) {
            double t = (double) i / points;
            double px = x1 + (x2 - x1) * t, py = y1 + (y2 - y1) * t, pz = z1 + (z2 - z1) * t;
            if (client.player.squaredDistanceTo(px, py, pz) < 64 * 64) {
                client.particleManager.addParticle(ParticleTypes.END_ROD, px, py, pz, 0, 0, 0);
            }
        }
    }
}
