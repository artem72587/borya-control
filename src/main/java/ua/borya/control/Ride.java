package ua.borya.control;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.passive.HappyGhastEntity;
import net.minecraft.entity.vehicle.AbstractBoatEntity;
import net.minecraft.item.BoatItem;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/** Щасливий гаст і човен: сісти, керувати, злізти. */
final class Ride {
    private boolean wanted;
    private boolean leaving;
    private boolean steering;
    private boolean sneaking;
    private long useAt;
    private long wantedUntil;
    private long stayOffUntil;
    private long tick;

    void mount(boolean on) {
        wanted = on;
        leaving = !on;
        wantedUntil = tick + 600;
        // щоб одразу не сісти назад до того, за ким ідемо
        stayOffUntil = on ? 0 : tick + 600;
    }

    /**
     * @param goal куди летіти чи пливти, або null
     * @return true, якщо в цьому тіку ботом керує транспорт
     */
    boolean tick(MinecraftClient client, Vec3d goal, Entity leader) {
        tick++;
        ClientPlayerEntity self = client.player;
        if (self == null || client.world == null || client.interactionManager == null || !self.isAlive()) {
            release(client);
            wanted = false;
            leaving = false;
            return false;
        }
        Entity vehicle = self.getVehicle();
        if (vehicle != null) {
            wanted = false;
            steer(client, self, vehicle, goal);
            return true;
        }
        release(client);
        leaving = false;
        if (wanted && tick > wantedUntil) wanted = false;
        if (tick < stayOffUntil || self.currentScreenHandler != self.playerScreenHandler || self.isUsingItem()) {
            return false;
        }

        // той, за ким ідемо, вже летить - сідаємо до нього
        Entity shared = leader == null ? null : leader.getVehicle();
        if (shared instanceof HappyGhastEntity && shared.getPassengerList().size() < 4 && self.distanceTo(shared) < 6) {
            return board(client, self, shared);
        }
        boolean swim = goal != null && self.isTouchingWater() && self.getEntityPos().distanceTo(goal) > 10;
        if (!wanted && !swim) return false;

        Entity best = null;
        for (Entity entity : client.world.getEntities()) {
            boolean ghast = wanted && entity instanceof HappyGhastEntity happy
                    && !happy.getEquippedStack(EquipmentSlot.BODY).isEmpty() && happy.getPassengerList().isEmpty();
            boolean boat = entity instanceof AbstractBoatEntity && entity.getPassengerList().isEmpty();
            if ((ghast || boat) && self.distanceTo(entity) < (wanted ? 32 : 6)
                    && (best == null || self.squaredDistanceTo(entity) < self.squaredDistanceTo(best))) {
                best = entity;
            }
        }
        if (best != null) return board(client, self, best);
        return placeBoat(client, self, goal);
    }

    private boolean board(MinecraftClient client, ClientPlayerEntity self, Entity vehicle) {
        Vec3d to = vehicle.getEntityPos();
        if (self.distanceTo(vehicle) > 4.5) {
            lookAt(self, to);
            client.options.forwardKey.setPressed(true);
            client.options.jumpKey.setPressed(self.isTouchingWater() || self.horizontalCollision);
            steering = true;
            return true;
        }
        release(client);
        BaritoneBridge.execute("stop");
        lookAt(self, to.add(0, vehicle.getHeight() / 2, 0));
        if (tick < useAt) return true;
        useAt = tick + 15;
        // ножицями зняли б збрую, тому беремо порожню руку або будь-що інше
        int hand = -1;
        for (int i = 0; i < 9 && hand < 0; i++) {
            if (self.getInventory().getStack(i).isEmpty()) hand = i;
        }
        for (int i = 0; i < 9 && hand < 0; i++) {
            var stack = self.getInventory().getStack(i);
            if (!stack.isOf(Items.SHEARS) && !stack.isOf(Items.SNOWBALL) && !stack.isOf(Items.LEAD)) hand = i;
        }
        if (hand < 0) return true;
        self.getInventory().setSelectedSlot(hand);
        client.interactionManager.interactEntity(self, vehicle, Hand.MAIN_HAND);
        return true;
    }

    private boolean placeBoat(MinecraftClient client, ClientPlayerEntity self, Vec3d goal) {
        if (!self.isTouchingWater()) return false;
        int slot = -1;
        for (int i = 0; i < 36 && slot < 0; i++) {
            if (self.getInventory().getStack(i).getItem() instanceof BoatItem) slot = i;
        }
        if (slot < 0) return false;
        // з-під води човен не поставити: спершу виринаємо
        client.options.jumpKey.setPressed(true);
        steering = true;
        if (self.isSubmergedInWater()) return true;
        if (slot > 8) {
            client.interactionManager.clickSlot(self.playerScreenHandler.syncId, slot, 7,
                    net.minecraft.screen.slot.SlotActionType.SWAP, self);
            slot = 7;
        }
        self.getInventory().setSelectedSlot(slot);
        if (goal != null) lookAt(self, goal);
        self.setPitch(45);
        if (tick >= useAt) {
            useAt = tick + 20;
            BaritoneBridge.execute("stop");
            client.interactionManager.interactItem(self, Hand.MAIN_HAND);
        }
        return true;
    }

    private void steer(MinecraftClient client, ClientPlayerEntity self, Entity vehicle, Vec3d goal) {
        release(client);
        boolean ghast = vehicle instanceof HappyGhastEntity;
        if (ghast && leaving) {
            // спершу сідаємо на землю, щоб не розбитися
            if (groundNear(client, vehicle)) {
                sneak(client);
            } else if (vehicle.getFirstPassenger() == self) {
                self.setPitch(89);
                client.options.forwardKey.setPressed(true);
                steering = true;
            }
            return;
        }
        if (!ghast && leaving) {
            sneak(client);
            return;
        }
        if (vehicle.getFirstPassenger() != self || goal == null) return;
        double dx = goal.x - vehicle.getX(), dz = goal.z - vehicle.getZ();
        double flat = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        steering = true;
        if (ghast) {
            // здалеку летимо високо, щоб не врізатися в рельєф
            double height = goal.y + (flat > 24 ? 20 : 4);
            double dy = height - vehicle.getY();
            if (flat > 1) self.setYaw(yaw);
            boolean climb = dy > 3 || vehicle.horizontalCollision;
            client.options.jumpKey.setPressed(climb);
            if (flat > 6) {
                self.setPitch((float) MathHelper.clamp(-Math.toDegrees(Math.atan2(dy, flat)), -45, 45));
                client.options.forwardKey.setPressed(true);
            } else if (dy < -3) {
                self.setPitch(89);
                client.options.forwardKey.setPressed(true);
            }
            return;
        }
        if (flat < 4 || vehicle.isOnGround() && !vehicle.isTouchingWater()) {
            sneak(client);
            return;
        }
        float turn = MathHelper.wrapDegrees(yaw - vehicle.getYaw());
        client.options.rightKey.setPressed(turn > 8);
        client.options.leftKey.setPressed(turn < -8);
        client.options.forwardKey.setPressed(Math.abs(turn) < 60);
    }

    private static boolean groundNear(MinecraftClient client, Entity vehicle) {
        BlockPos feet = BlockPos.ofFloored(vehicle.getX(), vehicle.getY(), vehicle.getZ());
        for (int down = 0; down <= 3; down++) {
            BlockPos pos = feet.down(down);
            if (!client.world.getBlockState(pos).getCollisionShape(client.world, pos).isEmpty()) return true;
        }
        return false;
    }

    private void sneak(MinecraftClient client) {
        client.options.sneakKey.setPressed(true);
        sneaking = true;
        steering = true;
    }

    private void release(MinecraftClient client) {
        if (client.options == null) return;
        if (sneaking) client.options.sneakKey.setPressed(false);
        sneaking = false;
        if (!steering) return;
        steering = false;
        client.options.forwardKey.setPressed(false);
        client.options.leftKey.setPressed(false);
        client.options.rightKey.setPressed(false);
        client.options.jumpKey.setPressed(false);
    }

    private static void lookAt(ClientPlayerEntity self, Vec3d point) {
        double dx = point.x - self.getX(), dy = point.y - self.getEyeY(), dz = point.z - self.getZ();
        self.setYaw((float) Math.toDegrees(Math.atan2(-dx, dz)));
        self.setPitch((float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
    }
}
