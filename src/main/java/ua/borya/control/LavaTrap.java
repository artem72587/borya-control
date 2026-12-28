package ua.borya.control;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** Гравець, якого б'є бот, стоїть на місці поруч: ллємо лаву під нього і за секунду забираємо її у відро. */
public final class LavaTrap implements ClientModInitializer {
    private AbstractClientPlayerEntity victim;
    private BlockPos lava;
    private long attackedAt;
    private long placedAt;
    private long readyAt;
    private int still;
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
        if (self == null || client.world == null || BoryaControlClient.config.mode != Config.Mode.BOT) {
            victim = null;
            lava = null;
            return;
        }
        if (self.currentScreenHandler != self.playerScreenHandler || self.isUsingItem()) return;
        if (lava != null) {
            takeBack(client, self);
            return;
        }
        if (victim == null) return;
        if (!self.isAlive() || !victim.isAlive() || victim.getEntityWorld() != client.world || tick - attackedAt > 100) {
            victim = null;
            still = 0;
            return;
        }
        boolean standing = Math.abs(victim.getX() - victim.lastX) + Math.abs(victim.getZ() - victim.lastZ) < 0.02;
        still = standing ? still + 1 : 0;
        if (still < 15 || tick < readyAt) return;
        double distance = self.distanceTo(victim);
        if (distance < 2.5 || distance > 4.5 || !self.isOnGround() || !self.canSee(victim)) return;
        // своїх лавою не обливаємо
        for (AbstractClientPlayerEntity player : client.world.getPlayers()) {
            if (player != self && player != victim && player.distanceTo(victim) < 6
                    && BoryaControlClient.config.isTeammate(player.getGameProfile().name())) return;
        }
        BlockPos feet = victim.getBlockPos();
        if (!client.world.getBlockState(feet).isAir() || client.world.getBlockState(feet.down()).isAir()) return;
        if (!hold(client, Items.LAVA_BUCKET)) return;
        Gear.look(self, new Vec3d(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5));
        // лава має стати саме під ціль, а не на блок дорогою до неї
        if (!(self.raycast(4.5, 1.0f, false) instanceof BlockHitResult hit)
                || !hit.getBlockPos().equals(feet.down()) || hit.getSide() != Direction.UP) return;
        client.interactionManager.interactItem(self, Hand.MAIN_HAND);
        self.swingHand(Hand.MAIN_HAND);
        lava = feet;
        placedAt = tick;
        readyAt = tick + 300;
        still = 0;
    }

    /** Забираємо лаву, поки вона не розтеклася (в звичайному світі це 30 тіків на блок). */
    private void takeBack(MinecraftClient client, ClientPlayerEntity self) {
        long age = tick - placedAt;
        if (age < 24) return;
        if (age > 120 || age > 30 && !client.world.getBlockState(lava).isOf(Blocks.LAVA)) {
            lava = null;
            return;
        }
        Vec3d point = new Vec3d(lava.getX() + 0.5, lava.getY() + 0.6, lava.getZ() + 0.5);
        if (age % 6 != 0 || self.getEyePos().distanceTo(point) > 4.5 || !hold(client, Items.BUCKET)) return;
        Gear.look(self, point);
        client.interactionManager.interactItem(self, Hand.MAIN_HAND);
        self.swingHand(Hand.MAIN_HAND);
    }

    private static boolean hold(MinecraftClient client, Item item) {
        return Gear.hold(client, Gear.best(client.player, stack -> stack.isOf(item) ? 1 : 0));
    }
}
