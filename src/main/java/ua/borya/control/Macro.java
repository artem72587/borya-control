package ua.borya.control;

import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Виконує записані кроки: goto x y z | use x y z сторона px py pz | break x y z px py pz |
 * place x y z блок | take предмет n | put предмет n | close | cmd команда | wait секунди | minecycle
 */
final class Macro {
    private final List<String> steps;
    private final boolean loop;
    private final Config config;
    private final Consumer<String> path;
    private final Consumer<BlockPos> dig;
    private final Consumer<String> report;
    private int pc;
    private int wait;
    private int timer;
    private int moved;
    private int skipped;
    private int deferred;
    private boolean started;
    private MineCycle cycle;

    Macro(List<String> steps, boolean loop, Config config, Consumer<String> path, Consumer<BlockPos> dig,
          Consumer<String> report) {
        this.steps = new ArrayList<>(steps);
        this.loop = loop;
        this.config = config;
        this.path = path;
        this.dig = dig;
        this.report = report;
    }

    /** Після бою продовжуємо з того самого кроку. */
    void reset() {
        wait = 0;
        timer = 0;
        moved = 0;
        started = false;
        if (cycle != null) cycle.reset();
    }

    private void next() {
        pc++;
        reset();
    }

    private void skip(String why) {
        skipped++;
        report.accept("Пропускаю крок " + (pc + 1) + ": " + why);
        next();
    }

    private static BlockPos pos(String[] p, int from) {
        return new BlockPos(Integer.parseInt(p[from]), Integer.parseInt(p[from + 1]), Integer.parseInt(p[from + 2]));
    }

    /** @return true, коли все виконано */
    boolean tick(MinecraftClient client) {
        if (wait > 0) {
            wait--;
            return false;
        }
        if (pc >= steps.size()) {
            if (!loop || steps.isEmpty()) {
                report.accept("Задачу виконано, пропущено кроків: " + skipped);
                return true;
            }
            pc = 0;
            wait = 40;
            return false;
        }
        timer++;
        try {
            run(client, steps.get(pc).strip().split("\\s+"));
        } catch (RuntimeException e) {
            skip("невірний запис");
        }
        return false;
    }

    private void run(MinecraftClient client, String[] p) {
        ClientPlayerEntity self = client.player;
        ScreenHandler handler = self.currentScreenHandler;
        boolean open = handler != self.playerScreenHandler;
        switch (p[0]) {
            case "minecycle" -> {
                if (cycle == null) cycle = new MineCycle(config, path, report);
                if (cycle.tick(client)) {
                    cycle = null;
                    next();
                }
            }
            case "wait" -> {
                wait = Math.max(1, Integer.parseInt(p[1])) * 20;
                pc++;
                timer = 0;
            }
            case "cmd" -> {
                String command = String.join(" ", java.util.Arrays.copyOfRange(p, 1, p.length));
                if (!command.matches("(?i)(l|log|login|reg|register)( .*)?")) {
                    self.networkHandler.sendChatCommand(command);
                }
                next();
                // після телепорту треба постояти і дочекатися світу
                wait = command.matches("(?i)(home|tpa|spawn|warp|back|rtp)\\b.*") ? 160 : 20;
            }
            case "goto" -> {
                if (arrive(pos(p, 1))) next();
            }
            case "use" -> {
                if (!arrive(pos(p, 5))) return;
                BlockPos block = pos(p, 1);
                Direction side = Direction.valueOf(p[4].toUpperCase());
                interact(client, block, side);
                next();
                wait = 15;
            }
            case "take", "put" -> {
                if (!open) {
                    // екран закрився (бій): відкриваємо знову
                    int use = pc;
                    while (use > 0 && !steps.get(use).startsWith("use ")) use--;
                    if (timer > 2 || !steps.get(use).startsWith("use ")) skip("контейнер не відкритий");
                    else pc = use;
                    return;
                }
                transfer(client, handler, p[0].equals("take"), p[1], Integer.parseInt(p[2]));
            }
            case "close" -> {
                if (open) self.closeHandledScreen();
                next();
                wait = 10;
            }
            case "break" -> {
                BlockPos block = pos(p, 1);
                if (client.world.getBlockState(block).isAir()) {
                    BaritoneBridge.execute("stop");
                    BaritoneBridge.execute("sel clear");
                    next();
                } else if (config.isProtected(block.getX(), block.getZ())) {
                    skip("приват");
                } else if (!started) {
                    if (p.length >= 7 && !arrive(pos(p, 4))) return;
                    dig.accept(block);
                    started = true;
                    timer = 0;
                } else if (timer > 600) {
                    BaritoneBridge.execute("stop");
                    skip("не вдалося зламати");
                }
            }
            case "place" -> place(client, pos(p, 1), p[4]);
            default -> skip("невідома дія");
        }
    }

    private boolean arrive(BlockPos where) {
        ClientPlayerEntity self = MinecraftClient.getInstance().player;
        if (self.getEntityPos().squaredDistanceTo(Vec3d.ofBottomCenter(where)) <= 2.5) {
            BaritoneBridge.execute("stop");
            return true;
        }
        if (timer > 1200) {
            skip("не можу дійти");
            return false;
        }
        path.accept("goto " + where.getX() + " " + where.getY() + " " + where.getZ());
        return false;
    }

    private void interact(MinecraftClient client, BlockPos block, Direction side) {
        Vec3d hit = Vec3d.ofCenter(block).add(side.getOffsetX() * 0.5, side.getOffsetY() * 0.5, side.getOffsetZ() * 0.5);
        Gear.look(client.player, hit);
        client.interactionManager.interactBlock(client.player, Hand.MAIN_HAND,
                new BlockHitResult(hit, side, block, false));
        client.player.swingHand(Hand.MAIN_HAND);
    }

    private static String id(ItemStack stack) {
        return Registries.ITEM.getId(stack.getItem()).toString();
    }

    /** Переносить стаки потрібного предмета shift-кліком. */
    private void transfer(MinecraftClient client, ScreenHandler handler, boolean take, String item, int amount) {
        int size = handler.slots.size() - 36;
        if (moved < amount) {
            for (int i = take ? 0 : size; i < (take ? size : handler.slots.size()); i++) {
                Slot slot = handler.getSlot(i);
                if (slot.hasStack() && id(slot.getStack()).equals(item)) {
                    int count = slot.getStack().getCount();
                    client.interactionManager.clickSlot(handler.syncId, i, 0, SlotActionType.QUICK_MOVE, client.player);
                    moved += count;
                    wait = 4;
                    if (timer > 80) next();
                    return;
                }
            }
        }
        next();
        wait = 4;
    }

    private void place(MinecraftClient client, BlockPos target, String blockId) {
        ClientPlayerEntity self = client.player;
        BlockState current = client.world.getBlockState(target);
        if (!current.isReplaceable()) {
            next();
            return;
        }
        if (config.isProtected(target.getX(), target.getZ())) {
            skip("приват");
            return;
        }
        var block = Registries.BLOCK.get(Identifier.of(blockId));
        int index = Gear.best(self, s -> s.getItem() instanceof BlockItem item && item.getBlock() == block ? 1 : 0);
        if (index < 0) {
            skip("немає блоку " + blockId);
            return;
        }
        Direction support = null;
        for (Direction direction : Direction.values()) {
            if (!client.world.getBlockState(target.offset(direction)).isReplaceable()) {
                support = direction;
                break;
            }
        }
        if (support == null) {
            // поки нема до чого ставити: повернемось пізніше
            if (deferred++ > steps.size() * 3) skip("нема опори");
            else {
                steps.add(steps.remove(pc));
                reset();
            }
            return;
        }
        boolean inside = new net.minecraft.util.math.Box(target).intersects(self.getBoundingBox());
        if (inside || self.getEyePos().squaredDistanceTo(Vec3d.ofCenter(target)) > 20) {
            BlockPos stand = standing(client, target);
            if (stand == null || timer > 600) skip("не дістаю");
            else path.accept("goto " + stand.getX() + " " + stand.getY() + " " + stand.getZ());
            return;
        }
        BaritoneBridge.execute("stop");
        if (!Gear.hold(client, index)) return;
        interact(client, target.offset(support), support.getOpposite());
        wait = 5;
        if (timer > 100) skip("блок не ставиться");
    }

    /** Місце, звідки можна дотягнутися до клітинки. */
    private static BlockPos standing(MinecraftClient client, BlockPos target) {
        for (BlockPos pos : BlockPos.iterateOutwards(target, 3, 4, 3)) {
            if ((pos.getX() == target.getX() && pos.getZ() == target.getZ())
                    || !client.world.getBlockState(pos).isReplaceable()
                    || !client.world.getBlockState(pos.up()).isReplaceable()
                    || client.world.getBlockState(pos.down()).isReplaceable()) continue;
            if (Vec3d.ofBottomCenter(pos).add(0, 1.6, 0).squaredDistanceTo(Vec3d.ofCenter(target)) <= 18) {
                return pos.toImmutable();
            }
        }
        return null;
    }
}
