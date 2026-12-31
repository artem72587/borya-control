package ua.borya.control;

import net.minecraft.block.entity.BarrelBlockEntity;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.MarkerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import org.lwjgl.glfw.GLFW;

/** Вільна камера: позначити скрині та ділянки, де можна копати. */
final class CamScreen extends Screen {
    private static final String[] MODES = {"potions", "fuel", "blocks", "wood", "farm", "storage", "dig", "erase"};
    private static final String[] LABELS = {"Скриня: для зілля", "Скриня: вугілля", "Скриня: блоки",
            "Скриня: дерево", "Скриня: ферма", "Скриня: інше", "Можна копати (2 кути)", "Прибрати позначку"};

    private static int mode;
    private Entity camera;
    private Vec3d pos;
    private float yaw, pitch, health;
    private double lastMouseX, lastMouseY;
    private long lastNanos, lastDraw;
    private boolean wasClicked = true;
    private BlockPos corner;
    private String message = "Клацніть на блок. ПКМ - крутити, WASD/пробіл/Shift - летіти";

    CamScreen() {
        super(Text.literal("Камера"));
    }

    @Override
    protected void init() {
        Config config = BoryaControlClient.config;
        int left = width / 2 - 155;
        button(LABELS[mode], left, 4, 130, () -> {
            mode = (mode + 1) % MODES.length;
            corner = null;
            clearAndInit();
        });
        button(config.digOnly ? "Копати лише в зонах: так" : "Копати лише в зонах: ні", left + 133, 4, 140, () -> {
            config.digOnly = !config.digOnly;
            sync();
            clearAndInit();
        });
        button("Вийти", left + 276, 4, 40, this::close);

        if (camera == null && client.player != null && client.world != null) {
            pos = client.player.getEyePos();
            yaw = client.player.getYaw();
            pitch = client.player.getPitch();
            health = client.player.getHealth();
            camera = new MarkerEntity(EntityType.MARKER, client.world);
            camera.refreshPositionAndAngles(pos.x, pos.y, pos.z, yaw, pitch);
            client.setCameraEntity(camera);
        }
    }

    private void button(String label, int x, int y, int w, Runnable action) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> action.run())
                .dimensions(x, y, w, 16).build());
    }

    private void sync() {
        BoryaControlClient.save();
        BoryaControlClient.send("team", "");
    }

    private boolean key(int code) {
        return GLFW.glfwGetKey(client.getWindow().getHandle(), code) == GLFW.GLFW_PRESS;
    }

    private boolean mouse(int button) {
        return GLFW.glfwGetMouseButton(client.getWindow().getHandle(), button) == GLFW.GLFW_PRESS;
    }

    private static Vec3d direction(float yaw, float pitch) {
        double y = Math.toRadians(yaw), p = Math.toRadians(pitch);
        return new Vec3d(-Math.sin(y) * Math.cos(p), -Math.sin(p), Math.cos(y) * Math.cos(p));
    }

    /** Блок під курсором або null. */
    private BlockPos pick(int mouseX, int mouseY) {
        Vec3d forward = direction(yaw, pitch);
        double y = Math.toRadians(yaw);
        Vec3d right = new Vec3d(-Math.cos(y), 0, -Math.sin(y));
        Vec3d up = right.crossProduct(forward);
        double half = Math.tan(Math.toRadians(client.options.getFov().getValue()) / 2);
        double nx = (mouseX * 2.0 / width - 1) * half * width / height;
        double ny = (1 - mouseY * 2.0 / height) * half;
        Vec3d ray = forward.add(right.multiply(nx)).add(up.multiply(ny)).normalize();
        BlockHitResult hit = client.world.raycast(new RaycastContext(pos, pos.add(ray.multiply(64)),
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, camera));
        return hit.getType() == HitResult.Type.BLOCK ? hit.getBlockPos() : null;
    }

    private void click(BlockPos block) {
        Config config = BoryaControlClient.config;
        String at = block.getX() + " " + block.getY() + " " + block.getZ();
        if (MODES[mode].equals("erase")) {
            boolean removed = config.chests.removeIf(chest -> chest.startsWith(at + " "));
            removed |= config.digZones.removeIf(zone -> Config.inside(zone, block.getX() + 0.5, block.getZ() + 0.5));
            message = removed ? "Позначку прибрано" : "Тут немає позначки";
        } else if (MODES[mode].equals("dig")) {
            if (corner == null) {
                corner = block;
                message = "Перший кут є, клацніть на протилежний";
                return;
            }
            config.digZones.add(corner.getX() + " " + corner.getZ() + " " + block.getX() + " " + block.getZ());
            corner = null;
            message = "Тут можна копати";
        } else {
            BlockEntity entity = client.world.getBlockEntity(block);
            if (!(entity instanceof ChestBlockEntity || entity instanceof BarrelBlockEntity
                    || entity instanceof ShulkerBoxBlockEntity)) {
                message = "Це не скриня і не бочка";
                return;
            }
            config.chests.removeIf(chest -> chest.startsWith(at + " "));
            config.chests.add(at + " " + MODES[mode]);
            message = LABELS[mode] + " - позначено";
        }
        sync();
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        if (camera == null || client.player == null || client.player.getHealth() < health) {
            // вас б'ють - одразу повертаємо камеру
            close();
            return;
        }
        health = client.player.getHealth();
        long now = System.nanoTime();
        double seconds = lastNanos == 0 ? 0 : Math.min(0.1, (now - lastNanos) / 1.0e9);
        lastNanos = now;

        if (mouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT)) {
            yaw += (float) (mouseX - lastMouseX) * 0.4f;
            pitch = (float) Math.max(-90, Math.min(90, pitch + (mouseY - lastMouseY) * 0.4));
        }
        lastMouseX = mouseX;
        lastMouseY = mouseY;

        Vec3d ahead = direction(yaw, 0);
        Vec3d side = new Vec3d(-ahead.z, 0, ahead.x);
        Vec3d move = Vec3d.ZERO;
        if (key(GLFW.GLFW_KEY_W)) move = move.add(ahead);
        if (key(GLFW.GLFW_KEY_S)) move = move.subtract(ahead);
        if (key(GLFW.GLFW_KEY_D)) move = move.add(side);
        if (key(GLFW.GLFW_KEY_A)) move = move.subtract(side);
        if (key(GLFW.GLFW_KEY_SPACE)) move = move.add(0, 1, 0);
        if (key(GLFW.GLFW_KEY_LEFT_SHIFT)) move = move.add(0, -1, 0);
        Vec3d next = pos.add(move.multiply(12 * seconds));
        if (next.distanceTo(client.player.getEyePos()) < 64) pos = next;
        camera.refreshPositionAndAngles(pos.x, pos.y, pos.z, yaw, pitch);

        boolean clicked = mouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
        BlockPos under = pick(mouseX, mouseY);
        if (clicked && !wasClicked && mouseY > 24 && under != null) click(under);
        wasClicked = clicked;

        if (now - lastDraw > 500_000_000L) {
            lastDraw = now;
            outline(client);
        }
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, message, width / 2, 24, 0xFFFFFF55);
        if (under != null) {
            String at = under.getX() + " " + under.getY() + " " + under.getZ();
            for (String chest : BoryaControlClient.config.chests) {
                if (!chest.startsWith(at + " ")) continue;
                String kind = chest.substring(at.length() + 1);
                for (int i = 0; i < MODES.length; i++) {
                    if (MODES[i].equals(kind)) {
                        context.drawCenteredTextWithShadow(textRenderer, LABELS[i], mouseX, mouseY - 12, 0xFF55FF55);
                    }
                }
            }
        }
    }

    private void outline(MinecraftClient client) {
        Config config = BoryaControlClient.config;
        for (String chest : config.chests) {
            String[] p = chest.split(" ");
            int x = Integer.parseInt(p[0]), y = Integer.parseInt(p[1]), z = Integer.parseInt(p[2]);
            Hud.box(client, x, y, z, x + 1, y + 1, z + 1);
        }
        for (String zone : config.digZones) {
            String[] p = zone.split(" ");
            int x1 = Integer.parseInt(p[0]), z1 = Integer.parseInt(p[1]);
            int x2 = Integer.parseInt(p[2]), z2 = Integer.parseInt(p[3]);
            int y = client.player.getBlockY();
            Hud.box(client, Math.min(x1, x2), y, Math.min(z1, z2),
                    Math.max(x1, x2) + 1, y + 1, Math.max(z1, z2) + 1);
        }
        if (corner != null) {
            Hud.box(client, corner.getX(), corner.getY(), corner.getZ(),
                    corner.getX() + 1, corner.getY() + 1, corner.getZ() + 1);
        }
    }

    /** Без затемнення та розмиття, щоб було видно світ. */
    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
    }

    @Override
    public void removed() {
        if (client.player != null) client.setCameraEntity(client.player);
        camera = null;
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
