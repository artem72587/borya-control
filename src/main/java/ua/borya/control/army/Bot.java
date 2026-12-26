package ua.borya.control.army;

import net.minecraft.block.BlockState;
import net.minecraft.block.CropBlock;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.EndermanEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.mob.ZombifiedPiglinEntity;
import net.minecraft.registry.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.UUID;
import java.util.function.Predicate;

/** Проста поведінка одного Борі (без Baritone). */
final class Bot {
    private enum Task { IDLE, FOLLOW, PROTECT, ATTACK, GOTO, MINE, FARM, TUNNEL, EXPLORE }

    private final int slot;
    private Task task = Task.IDLE;
    private boolean paused;
    private UUID owner;
    private String targetName = "";
    private Vec3d goal;
    private Identifier mineId;
    private BlockPos block;
    private Direction direction = Direction.NORTH;
    private float heading;
    private int timer;

    Bot(int slot) {
        this.slot = slot;
    }

    void stop() {
        task = Task.IDLE;
        paused = false;
        block = null;
        timer = 0;
    }

    String order(String action, String arg, ServerPlayerEntity from, ServerPlayerEntity self) {
        if (action.equals("pause")) {
            paused = true;
            halt(self);
            return "";
        }
        if (action.equals("resume")) {
            paused = false;
            return "";
        }
        stop();
        halt(self);
        owner = from.getUuid();
        switch (action) {
            case "stop" -> { }
            case "follow" -> {
                targetName = arg.isEmpty() ? from.getGameProfile().getName() : arg;
                task = Task.FOLLOW;
            }
            case "protect" -> {
                targetName = arg.isEmpty() ? from.getGameProfile().getName() : arg;
                task = Task.PROTECT;
            }
            case "attack" -> {
                if (arg.isEmpty()) return "Вкажіть нік";
                if (arg.equalsIgnoreCase(from.getGameProfile().getName()) || Army.isBot(arg)
                        || Army.TEAM.contains(arg.toLowerCase())) {
                    return arg + " свій, не атакуємо";
                }
                targetName = arg;
                task = Task.ATTACK;
            }
            case "goto" -> {
                String[] parts = arg.split("\\s+");
                try {
                    goal = new Vec3d(Integer.parseInt(parts[0]) + 0.5, Integer.parseInt(parts[1]),
                            Integer.parseInt(parts[2]) + 0.5);
                } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
                    return "Формат: x y z";
                }
                task = Task.GOTO;
            }
            case "mine" -> {
                mineId = Identifier.tryParse(arg);
                if (mineId == null || !Registries.BLOCK.containsId(mineId)) return "Немає такого блоку: " + arg;
                task = Task.MINE;
            }
            case "farm" -> task = Task.FARM;
            case "tunnel" -> {
                direction = from.getHorizontalFacing();
                task = Task.TUNNEL;
            }
            case "explore" -> {
                heading = slot * 36.0f;
                task = Task.EXPLORE;
            }
            default -> {
                return "Невідома дія: " + action;
            }
        }
        return "";
    }

    void tick(MinecraftServer server, ServerPlayerEntity self) {
        if (task == Task.IDLE || paused) return;
        halt(self);
        timer++;
        ServerWorld world = self.getServerWorld();
        switch (task) {
            case FOLLOW -> follow(server.getPlayerManager().getPlayer(targetName), self);
            case PROTECT -> {
                ServerPlayerEntity ward = server.getPlayerManager().getPlayer(targetName);
                if (ward == null || ward.getServerWorld() != world) return;
                LivingEntity mob = null;
                double best = Double.MAX_VALUE;
                for (LivingEntity candidate : world.getEntitiesByClass(LivingEntity.class,
                        ward.getBoundingBox().expand(10), e -> e instanceof Monster && e.isAlive()
                                && !(e instanceof EndermanEntity) && !(e instanceof ZombifiedPiglinEntity))) {
                    double distance = self.squaredDistanceTo(candidate);
                    if (distance < best) {
                        best = distance;
                        mob = candidate;
                    }
                }
                if (mob != null) fight(self, mob);
                else follow(ward, self);
            }
            case ATTACK -> {
                ServerPlayerEntity victim = server.getPlayerManager().getPlayer(targetName);
                if (victim != null && victim.isAlive() && victim.getServerWorld() == world
                        && !Army.TEAM.contains(targetName.toLowerCase())) {
                    fight(self, victim);
                }
            }
            case GOTO -> {
                if (walk(self, goal, 1.0)) task = Task.IDLE;
                else if (timer > 600) {
                    self.teleport(world, goal.x, goal.y, goal.z, self.getYaw(), 0);
                    task = Task.IDLE;
                }
            }
            case MINE -> mine(self, world, state -> Registries.BLOCK.getId(state.getBlock()).equals(mineId));
            case FARM -> mine(self, world,
                    state -> state.getBlock() instanceof CropBlock crop && crop.isMature(state));
            case TUNNEL -> tunnel(self, world);
            case EXPLORE -> {
                if (self.horizontalCollision && timer % 40 == 0) heading += 90;
                double angle = Math.toRadians(heading);
                walk(self, self.getPos().add(-Math.sin(angle) * 8, 0, Math.cos(angle) * 8), 0.5);
            }
            default -> { }
        }
    }

    private static void halt(ServerPlayerEntity self) {
        self.forwardSpeed = 0;
        self.setJumping(false);
        self.setSprinting(false);
    }

    private static void face(ServerPlayerEntity self, Vec3d point) {
        Vec3d delta = point.subtract(self.getEyePos());
        float yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
        double flat = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        self.setYaw(yaw);
        self.setHeadYaw(yaw);
        self.setPitch((float) -Math.toDegrees(Math.atan2(delta.y, flat)));
    }

    /** @return true, якщо вже на місці */
    private static boolean walk(ServerPlayerEntity self, Vec3d to, double near) {
        double dx = to.x - self.getX();
        double dz = to.z - self.getZ();
        double flat = dx * dx + dz * dz;
        if (flat <= near * near) return true;
        face(self, new Vec3d(to.x, self.getEyeY(), to.z));
        self.forwardSpeed = 1.0f;
        self.setSprinting(flat > 36);
        self.setJumping(self.isTouchingWater() || (self.horizontalCollision && self.isOnGround()));
        return false;
    }

    private void follow(ServerPlayerEntity leader, ServerPlayerEntity self) {
        if (leader == null || leader == self) return;
        if (leader.getServerWorld() != self.getServerWorld() || self.squaredDistanceTo(leader) > 900) {
            self.teleport(leader.getServerWorld(), leader.getX(), leader.getY(), leader.getZ(),
                    self.getYaw(), 0);
            return;
        }
        // кожен Боря тримається свого місця в колі навколо лідера
        double angle = Math.PI * 2 * slot / Army.SIZE;
        walk(self, leader.getPos().add(Math.cos(angle) * 2.5, 0, Math.sin(angle) * 2.5), 0.8);
    }

    private static void fight(ServerPlayerEntity self, LivingEntity victim) {
        boolean close = self.squaredDistanceTo(victim) <= 9;
        if (!close) walk(self, victim.getPos(), 1.5);
        face(self, victim.getEyePos());
        if (close && self.canSee(victim) && self.getAttackCooldownProgress(0.5f) >= 1.0f) {
            self.attack(victim);
            self.swingHand(Hand.MAIN_HAND);
        }
    }

    private static boolean breakable(ServerWorld world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        return !state.isAir() && state.getFluidState().isEmpty() && !state.hasBlockEntity()
                && state.getHardness(world, pos) >= 0;
    }

    private static void dig(ServerPlayerEntity self, ServerWorld world, BlockPos pos) {
        if (breakable(world, pos)) {
            world.breakBlock(pos, true, self);
            self.swingHand(Hand.MAIN_HAND);
        }
    }

    private void mine(ServerPlayerEntity self, ServerWorld world, Predicate<BlockState> wanted) {
        if (block == null || !wanted.test(world.getBlockState(block))) {
            block = null;
            if (timer % 20 != 0) return;
            for (BlockPos pos : BlockPos.iterateOutwards(self.getBlockPos(), 24, 12, 24)) {
                BlockPos found = pos.toImmutable();
                if (wanted.test(world.getBlockState(found))
                        && Army.BOTS.values().stream().noneMatch(other -> found.equals(other.block))) {
                    block = found;
                    timer = 0;
                    break;
                }
            }
            return;
        }
        Vec3d center = Vec3d.ofCenter(block);
        if (self.getEyePos().squaredDistanceTo(center) <= 20) {
            face(self, center);
            if (timer % 15 == 0) {
                BlockState state = world.getBlockState(block);
                dig(self, world, block);
                if (state.getBlock() instanceof CropBlock crop) world.setBlockState(block, crop.getDefaultState());
                block = null;
            }
            return;
        }
        walk(self, center, 0.7);
        if (timer % 15 == 0) {
            // прокопуємо шлях, якщо застрягли
            BlockPos ahead = self.getBlockPos().offset(self.getHorizontalFacing());
            if (self.horizontalCollision) {
                dig(self, world, ahead);
                dig(self, world, ahead.up());
            }
            if (block.getY() < self.getBlockY()) dig(self, world, self.getBlockPos().down());
        }
        if (timer > 400) {
            block = null;
            timer = 0;
        }
    }

    private void tunnel(ServerPlayerEntity self, ServerWorld world) {
        BlockPos ahead = self.getBlockPos().offset(direction);
        // не копаємо в лаву, воду чи прірву
        if (!world.getFluidState(ahead).isEmpty() || !world.getFluidState(ahead.up()).isEmpty()
                || !world.getFluidState(ahead.offset(direction)).isEmpty()
                || world.getBlockState(ahead.down()).isAir()) {
            task = Task.IDLE;
            return;
        }
        if (breakable(world, ahead) || breakable(world, ahead.up())) {
            face(self, Vec3d.ofCenter(ahead));
            if (timer % 10 == 0) {
                dig(self, world, ahead.up());
                dig(self, world, ahead);
            }
        } else {
            walk(self, Vec3d.ofBottomCenter(ahead), 0.2);
        }
    }
}
