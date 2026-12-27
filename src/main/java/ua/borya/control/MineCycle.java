package ua.borya.control;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** Етап 1: цикл шахти. Клавіша N вмикає та вимикає. Працює лише в режимі OFF, щоб не заважати боту. */
public final class MineCycle implements ClientModInitializer {
    private enum Stage { WARP, MINE, SELL, HOME, STORE_DIAMONDS, SMELT, STORE_IRON, CRAFT }

    private static final String ORES = "mine iron_ore deepslate_iron_ore diamond_ore deepslate_diamond_ore";

    private boolean running;
    private Stage stage;
    private int timer;
    private int wait;
    private int clicks;
    private BlockPos block;
    private final Set<BlockPos> visited = new HashSet<>();
    private Chores craft;
    private String craftResult = "";
    private String lastPath = "";
    private int pathAge;
    private int lastInput;
    private int stuck;
    private Set<String> sellList = Set.of();

    @Override
    public void onInitializeClient() {
        KeyBinding toggle = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.borya_control.mine", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_N,
                KeyBinding.Category.create(net.minecraft.util.Identifier.of("borya_control", "mine"))));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggle.wasPressed()) {
                if (running) stop(client, "Цикл шахти вимкнено");
                else start(client);
            }
            if (running) tick(client);
        });
    }

    private void start(MinecraftClient client) {
        if (client.player == null) return;
        if (BoryaControlClient.config.mode != Config.Mode.OFF) {
            say(client, "Спершу P -> режим OFF");
            return;
        }
        sellList = loadSellList();
        running = true;
        go(client, hasPickaxe(client.player) ? Stage.WARP : Stage.HOME);
        say(client, "Цикл шахти ввімкнено");
    }

    private void stop(MinecraftClient client, String why) {
        running = false;
        craft = null;
        BaritoneBridge.execute("stop");
        closeScreen(client);
        say(client, why);
    }

    private static void say(MinecraftClient client, String text) {
        if (client.player != null) client.player.sendMessage(Text.literal(text), false);
    }

    private static void closeScreen(MinecraftClient client) {
        if (client.player != null && client.player.currentScreenHandler != client.player.playerScreenHandler) {
            client.player.closeHandledScreen();
        }
    }

    /** Список того, що можна продавати: config/borya_mine_sell.txt, один id на рядок. */
    private static Set<String> loadSellList() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("borya_mine_sell.txt");
        List<String> defaults = List.of("minecraft:cobblestone", "minecraft:cobbled_deepslate", "minecraft:stone",
                "minecraft:deepslate", "minecraft:andesite", "minecraft:diorite", "minecraft:granite",
                "minecraft:tuff", "minecraft:gravel", "minecraft:dirt");
        try {
            if (!Files.exists(file)) Files.write(file, defaults);
            Set<String> result = new HashSet<>();
            for (String line : Files.readAllLines(file)) result.add(line.strip());
            return result;
        } catch (IOException e) {
            return new HashSet<>(defaults);
        }
    }

    private void go(MinecraftClient client, Stage next) {
        BaritoneBridge.execute("stop");
        closeScreen(client);
        stage = next;
        timer = 0;
        wait = 10;
        clicks = 0;
        block = null;
        visited.clear();
        lastPath = "";
        stuck = 0;
        lastInput = -1;
        craft = null;
    }

    private void tick(MinecraftClient client) {
        ClientPlayerEntity self = client.player;
        if (self == null || client.world == null || client.interactionManager == null) {
            running = false;
            return;
        }
        if (BoryaControlClient.config.mode != Config.Mode.OFF) {
            stop(client, "Режим змінено, цикл шахти зупинено");
            return;
        }
        if (!self.isAlive() || self.getHealth() <= BoryaControlClient.config.retreatHp) {
            stop(client, "Мало HP, зупиняюсь");
            return;
        }
        pathAge++;
        if (wait > 0) {
            wait--;
            return;
        }
        timer++;
        switch (stage) {
            case WARP -> {
                self.networkHandler.sendChatCommand("warp mine");
                go(client, Stage.MINE);
                wait = 160;
            }
            case MINE -> mine(client, self);
            case SELL -> sell(client, self);
            case HOME -> {
                self.networkHandler.sendChatCommand("clan home");
                go(client, Stage.STORE_DIAMONDS);
                wait = 160;
            }
            case STORE_DIAMONDS -> {
                if (deposit(client, self, s -> s.isOf(Items.DIAMOND))) go(client, Stage.SMELT);
            }
            case SMELT -> smelt(client, self);
            case STORE_IRON -> {
                if (deposit(client, self, s -> s.isOf(Items.IRON_INGOT))) go(client, Stage.CRAFT);
            }
            case CRAFT -> craftPickaxe(client, self);
        }
    }

    private void mine(MinecraftClient client, ClientPlayerEntity self) {
        if (BoryaControlClient.config.isProtected(self.getX(), self.getZ())) {
            stop(client, "Тут приват, не копаю");
            return;
        }
        if (timer == 1) {
            BaritoneBridge.execute("allowBreak true");
            String error = BaritoneBridge.execute(ORES);
            if (!error.isEmpty()) stop(client, error);
            return;
        }
        if (free(self) <= 2 || !hasPickaxe(self) || timer > 20 * 60 * 10) go(client, Stage.SELL);
    }

    private void sell(MinecraftClient client, ClientPlayerEntity self) {
        ScreenHandler handler = self.currentScreenHandler;
        if (timer == 1) {
            self.networkHandler.sendChatCommand("sell mine");
            wait = 40;
            return;
        }
        if (handler != self.playerScreenHandler && timer < 100) {
            for (int i = handler.slots.size() - 36; i < handler.slots.size(); i++) {
                ItemStack stack = handler.getSlot(i).getStack();
                if (!stack.isEmpty() && sellList.contains(Registries.ITEM.getId(stack.getItem()).toString())) {
                    client.interactionManager.clickSlot(handler.syncId, i, 0, SlotActionType.QUICK_MOVE, self);
                    wait = 4;
                    return;
                }
            }
        }
        go(client, Stage.HOME);
    }

    /** @return true, коли все потрібне складено */
    private boolean deposit(MinecraftClient client, ClientPlayerEntity self, Predicate<ItemStack> wanted) {
        ScreenHandler handler = self.currentScreenHandler;
        if (handler != self.playerScreenHandler) {
            for (int i = handler.slots.size() - 36; i < handler.slots.size(); i++) {
                ItemStack stack = handler.getSlot(i).getStack();
                // clicks обмежує спроби, коли скриня повна
                if (!stack.isEmpty() && wanted.test(stack) && clicks < 40) {
                    clicks++;
                    client.interactionManager.clickSlot(handler.syncId, i, 0, SlotActionType.QUICK_MOVE, self);
                    wait = 4;
                    return false;
                }
            }
            closeScreen(client);
            visited.add(block);
            block = null;
            clicks = 0;
            wait = 10;
            return false;
        }
        if (Gear.best(self, s -> wanted.test(s) ? 1 : 0) < 0) return true;
        if (open(client, self, Blocks.CHEST, Blocks.TRAPPED_CHEST, Blocks.BARREL)) wait = 20;
        return false;
    }

    private void smelt(MinecraftClient client, ClientPlayerEntity self) {
        ScreenHandler handler = self.currentScreenHandler;
        if (handler == self.playerScreenHandler) {
            if (Gear.count(self, Items.RAW_IRON) < 0) {
                go(client, Stage.STORE_IRON);
                return;
            }
            if (open(client, self, Blocks.FURNACE)) wait = 20;
            return;
        }
        if (handler.slots.size() != 39) {
            stop(client, "Відкрилася не піч");
            return;
        }
        if (handler.getSlot(2).hasStack()) {
            if (free(self) == 0) {
                stop(client, "Інвентар повний, нікуди забрати злитки");
                return;
            }
            client.interactionManager.clickSlot(handler.syncId, 2, 0, SlotActionType.QUICK_MOVE, self);
            wait = 5;
            return;
        }
        ItemStack input = handler.getSlot(0).getStack();
        for (int i = 3; i < 39; i++) {
            ItemStack stack = handler.getSlot(i).getStack();
            boolean raw = stack.isOf(Items.RAW_IRON) && (input.isEmpty() || input.getCount() < input.getMaxCount());
            boolean fuel = (stack.isOf(Items.COAL) || stack.isOf(Items.CHARCOAL)) && !handler.getSlot(1).hasStack();
            if (raw || fuel) {
                client.interactionManager.clickSlot(handler.syncId, i, 0, SlotActionType.QUICK_MOVE, self);
                wait = 5;
                return;
            }
        }
        if (input.isEmpty()) {
            closeScreen(client);
            wait = 10;
            return;
        }
        // одна руда плавиться 10 секунд; 30 секунд без змін означає, що немає палива
        stuck = input.getCount() == lastInput ? stuck + 1 : 0;
        lastInput = input.getCount();
        if (stuck > 30) stop(client, "Піч не плавить: немає палива");
        wait = 20;
    }

    private void craftPickaxe(MinecraftClient client, ClientPlayerEntity self) {
        if (craft == null) {
            if (hasPickaxe(self)) {
                go(client, Stage.WARP);
                return;
            }
            if (free(self) == 0) {
                stop(client, "Інвентар повний");
                return;
            }
            craftResult = "";
            craft = new Chores(Chores.Kind.CRAFT, BoryaControlClient.config, this::path,
                    text -> craftResult = text);
            craft.wantItem("minecraft:iron_pickaxe", 1);
        }
        craft.tick(client);
        if (!craft.done()) return;
        if (craftResult.startsWith("Скрафтив")) go(client, Stage.WARP);
        else stop(client, "Кирка не скрафтилась: " + craftResult);
    }

    /** Підходить до найближчого блоку потрібного типу та відкриває його. */
    private boolean open(MinecraftClient client, ClientPlayerEntity self, Block... types) {
        if (block == null) {
            for (BlockPos pos : BlockPos.iterateOutwards(self.getBlockPos(), 24, 8, 24)) {
                if (!visited.contains(pos) && List.of(types).contains(client.world.getBlockState(pos).getBlock())) {
                    block = pos.toImmutable();
                    break;
                }
            }
            timer = 0;
            if (block == null) {
                stop(client, "Немає вільної скрині або печі поруч");
                return false;
            }
        }
        if (timer > 600) {
            visited.add(block);
            block = null;
            return false;
        }
        Vec3d center = Vec3d.ofCenter(block);
        if (self.getEyePos().squaredDistanceTo(center) > 16) {
            for (Direction side : Direction.values()) {
                BlockPos near = block.offset(side);
                if (side.getOffsetY() == 0
                        && client.world.getBlockState(near).getCollisionShape(client.world, near).isEmpty()) {
                    path("goto " + near.getX() + " " + near.getY() + " " + near.getZ());
                    break;
                }
            }
            return false;
        }
        BaritoneBridge.execute("stop");
        Gear.look(self, center);
        client.interactionManager.interactBlock(self, Hand.MAIN_HAND,
                new BlockHitResult(center, Direction.UP, block, false));
        return true;
    }

    private void path(String command) {
        if (command.equals(lastPath) && pathAge < 40) return;
        BaritoneBridge.execute("allowBreak false");
        BaritoneBridge.execute(command);
        lastPath = command;
        pathAge = 0;
    }

    /** Чи є кирка, якій лишилося понад 20 ударів. */
    private static boolean hasPickaxe(ClientPlayerEntity self) {
        return Gear.best(self, s -> s.isIn(ItemTags.PICKAXES) && s.getMaxDamage() - s.getDamage() > 20 ? 1 : 0) >= 0;
    }

    private static int free(ClientPlayerEntity self) {
        int free = 0;
        for (int i = 0; i < 36; i++) {
            if (self.getInventory().getStack(i).isEmpty()) free++;
        }
        return free;
    }
}
