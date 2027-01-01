package ua.borya.control;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Vec3d;

/** Гравець, якого бив бот, тікає і слабший за нього: кидаємо едер-перл услід, далі б'є звичайний бій. */
public final class PearlChase implements ClientModInitializer {
    /** з меншим HP перл не кидаємо: він сам забирає здоров'я */
    private static final float MIN_HEALTH = 14;

    private AbstractClientPlayerEntity victim;
    private long attackedAt;
    private long thrownAt;
    private long tick;

    @Override
    public void onInitializeClient() {
        AttackEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            if (world.isClient() && entity instanceof AbstractClientPlayerEntity other
                    && !BoryaControlClient.config.isTeammate(other.getGameProfile().name())) {
                victim = other;
                attackedAt = tick;
            }
            return ActionResult.PASS;
        });
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(MinecraftClient client) {
        tick++;
        ClientPlayerEntity self = client.player;
        if (self == null || victim == null || BoryaControlClient.config.mode != Config.Mode.BOT) return;
        // ворог зник, помер або бій давно закінчився
        if (!self.isAlive() || !victim.isAlive() || victim.getEntityWorld() != client.world || tick - attackedAt > 200) {
            victim = null;
            return;
        }
        if (tick - thrownAt < 200 || self.currentScreenHandler != self.playerScreenHandler) return;
        double distance = self.distanceTo(victim);
        if (distance < 12 || distance > 35 || !self.canSee(victim)) return;
        boolean weaker = victim.getHealth() < self.getHealth() && victim.getArmor() <= self.getArmor();
        if (!weaker || self.getHealth() < MIN_HEALTH || victim.isInLava()) return;
        Vec3d away = victim.getEntityPos().subtract(self.getEntityPos());
        double fleeing = (victim.getX() - victim.lastX) * away.x + (victim.getZ() - victim.lastZ) * away.z;
        if (fleeing <= 0) return;
        // їжу та зілля не перериваємо, натягнутий лук можна відпустити
        if (self.isUsingItem()) {
            if (!self.getActiveItem().isOf(Items.BOW)) return;
            client.options.useKey.setPressed(false);
            client.interactionManager.stopUsingItem(self);
            return;
        }
        int pearl = Gear.best(self, stack -> stack.isOf(Items.ENDER_PEARL) ? 1 : 0);
        if (!Gear.hold(client, pearl)) return;
        aim(self);
        client.interactionManager.interactItem(self, Hand.MAIN_HAND);
        self.swingHand(Hand.MAIN_HAND);
        thrownAt = tick;
    }

    /** Наводимось туди, де ціль буде, з урахуванням падіння перла. */
    private void aim(ClientPlayerEntity self) {
        Vec3d eye = self.getEyePos();
        Vec3d point = victim.getEntityPos();
        double time = eye.distanceTo(point) / 1.5;
        point = point.add((victim.getX() - victim.lastX) * time, 0, (victim.getZ() - victim.lastZ) * time);
        double flat = Math.hypot(point.x - eye.x, point.z - eye.z);
        double height = point.y - eye.y;
        double low = -1.2;
        double high = 0.8;
        for (int i = 0; i < 20; i++) {
            double angle = (low + high) / 2;
            double x = 0, y = 0, vx = Math.cos(angle) * 1.5, vy = Math.sin(angle) * 1.5;
            for (int step = 0; step < 100 && x < flat; step++) {
                x += vx;
                y += vy;
                vx *= 0.99;
                vy = vy * 0.99 - 0.03;
            }
            if (y < height) low = angle;
            else high = angle;
        }
        self.setYaw((float) Math.toDegrees(Math.atan2(-(point.x - eye.x), point.z - eye.z)));
        self.setPitch((float) -Math.toDegrees(low));
    }
}
