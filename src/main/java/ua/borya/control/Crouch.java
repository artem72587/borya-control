package ua.borya.control;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.fluid.Fluids;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/** Проходи заввишки 1.5 блока: присідаємо і йдемо самі. */
final class Crouch {
    private Crouch() {}

    /** @return true, якщо цей тік бот крадеться; тоді інші рухи не потрібні */
    static boolean steer(MinecraftClient client, ClientPlayerEntity self, Vec3d to) {
        double dx = to.x - self.getX();
        double dz = to.z - self.getZ();
        if (dx * dx + dz * dz < 0.5 || dx * dx + dz * dz > 256 || Math.abs(to.y - self.getY()) > 1.5
                || !self.isOnGround()) return false;
        int sx = dx > 0 ? 1 : -1;
        int sz = dz > 0 ? 1 : -1;
        boolean xFirst = Math.abs(dx) >= Math.abs(dz);
        boolean under = !fits(client, self, self.getX(), self.getZ(), 1.8);
        BlockPos here = self.getBlockPos();
        for (int i = 0; i < 2; i++) {
            boolean alongX = (i == 0) == xFirst;
            if (Math.abs(alongX ? dx : dz) < 0.4) continue;
            BlockPos next = here.add(alongX ? sx : 0, 0, alongX ? 0 : sz);
            double x = next.getX() + 0.5, z = next.getZ() + 0.5;
            if (!fits(client, self, x, z, 1.5) || !safeFloor(client, self, x, z)) continue;
            if (!under && fits(client, self, x, z, 1.8)) continue;
            self.setYaw((float) Math.toDegrees(Math.atan2(-(x - self.getX()), z - self.getZ())));
            client.options.sneakKey.setPressed(true);
            client.options.forwardKey.setPressed(true);
            return true;
        }
        return false;
    }

    private static boolean fits(MinecraftClient client, ClientPlayerEntity self, double x, double z, double height) {
        double y = self.getY();
        return client.world.isSpaceEmpty(self, new Box(x - 0.3, y + 0.001, z - 0.3, x + 0.3, y + height, z + 0.3));
    }

    private static boolean safeFloor(MinecraftClient client, ClientPlayerEntity self, double x, double z) {
        BlockPos below = BlockPos.ofFloored(x, MathHelper.floor(self.getY() - 0.1), z);
        return !client.world.getBlockState(below).getCollisionShape(client.world, below).isEmpty()
                && !client.world.getFluidState(below.up()).isOf(Fluids.LAVA);
    }
}
