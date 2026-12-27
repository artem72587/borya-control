package ua.borya.control;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.LootableContainerBlockEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.screen.AbstractFurnaceScreenHandler;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Цикл шахти: warp -> копання -> sell -> clan home -> алмази в скриню -> переплавка ->
 * нова кирка -> залізо в скриню -> знову. Крок тіні-задачі "minecycle".
 */
final class MineCycle {
    private enum Phase {
        TO_MINE, MINE, SELL, TO_HOME, STORE_DIAMONDS, TAKE_FUEL, SMELT, TAKE_STICKS, TAKE_IRON, CRAFT,
        STORE_IRON, CHECK
    }

    /** config/borya_minecycle.json у теці клієнта бота */
    private static final class Settings {
        String warpCommand = "warp mine";
        String sellCommand = "sell mine";
        String homeCommand = "clan home";
        List<String> sellItems = List.of(
                "minecraft:cobblestone", "minecraft:cobbled_deepslate", "minecraft:stone", "minecraft:deepslate",
                "minecraft:andesite", "minecraft:diorite", "minecraft:granite", "minecraft:tuff",
                "minecraft:gravel", "minecraft:dirt", "minecraft:raw_copper", "minecraft:raw_gold",
                "minecraft:redstone", "minecraft:lapis_lazuli");
        /** слоти меню продажу, які натиснути після перенесення предметів, напр. "49" */
        String sellConfirmSlots = "";
    }

    private final Config config;
    private final Consumer<String> path;
    private final Consumer<String> report;
    private final Settings settings = load();
    private final Set<BlockPos> full = new HashSet<>();
    private final Set<BlockPos> searched = new HashSet<>();
    private final Set<Integer> tried = new HashSet<>();

    private Phase phase = Phase.TO_MINE;
    private String failure;
    private String note = "";
    private Chores craft;
    private BlockPos target;
    private Vec3d from;
    private boolean mining;
    private boolean furnaceBusy;
    private boolean synced;
    private int step;
    private int wait;
    private int tries;
    private int travel;
    private long lastTick;
    private long issuedAt;
    private long progressAt;
    private int progress = -1;

    MineCycle(Config config, Consumer<String> path, Consumer<String> report) {
        this.config = config;
        this.path = path;
        this.report = report;
    }

    private static Settings load() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("borya_minecycle.json");
        Gson gson = new GsonBuilder().setPrettyPrinting().create();
        try {
            if (Files.exists(file)) {
                Settings loaded = gson.fromJson(Files.readString(file, StandardCharsets.UTF_8), Settings.class);
                if (loaded != null) {
                    Settings defaults = new Settings();
                    if (loaded.warpCommand == null) loaded.warpCommand = defaults.warpCommand;
                    if (loaded.sellCommand == null) loaded.sellCommand = defaults.sellCommand;
                    if (loaded.homeCommand == null) loaded.homeCommand = defaults.homeCommand;
                    if (loaded.sellItems == null) loaded.sellItems = defaults.sellItems;
                    if (loaded.sellConfirmSlots == null) loaded.sellConfirmSlots = "";
                    return loaded;
                }
            } else {
                Files.createDirectories(file.getParent());
                Files.writeString(file, gson.toJson(new Settings()), StandardCharsets.UTF_8);
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("[borya] borya_minecycle.json: " + e);
        }
        return new Settings();
    }

    /** Бій, відступ, смерть або «Стоп»: припиняємо копати й починаємо поточний етап заново. */
    void reset() {
        stopMining();
        step = 0;
        wait = 0;
        travel = 0;
        tried.clear();
        if (craft != null) {
            craft.reset(MinecraftClient.getInstance());
            craft = null;
        }
        ClientPlayerEntity self = MinecraftClient.getInstance().player;
        if (self != null && failure == null && lowHealth(self)) {
            failure = "мало HP";
            if (self.isAlive()) command(self, settings.homeCommand);
        }
    }

    /** @return true, коли цикл зупинився */
    boolean tick(MinecraftClient client) {
        ClientPlayerEntity self = client.player;
        if (failure == null && lowHealth(self)) fail(client, "мало HP");
        if (failure != null) return stopped();
        long now = client.world.getTime();
        // пропуск тіків означає, що нас перервали (бій, їжа): Baritone треба запустити знову
        if (now - lastTick > 5) mining = false;
        lastTick = now;
        if (!synced) {
            // BotBrain має знати, що ламати блоки зараз заборонено
            path.accept("goto " + self.getBlockX() + " " + self.getBlockY() + " " + self.getBlockZ());
            BaritoneBridge.execute("stop");
            synced = true;
        }
        if (wait > 0) {
            wait--;
            return false;
        }
        switch (phase) {
            case TO_MINE -> {
                if (pickaxe(self) < 0) go(client, Phase.TO_HOME);
                else if (teleport(client, settings.warpCommand, false)) {
                    progress = -1;
                    go(client, Phase.MINE);
                }
            }
            case MINE -> mine(client, now);
            case SELL -> sell(client);
            case TO_HOME -> {
                if (teleport(client, settings.homeCommand, true)) {
                    full.clear();
                    searched.clear();
                    go(client, Phase.STORE_DIAMONDS);
                }
            }
            case STORE_DIAMONDS -> store(client, s -> s.isOf(Items.DIAMOND), Phase.TAKE_FUEL);
            case TAKE_FUEL -> take(client, MineCycle::isFuel,
                    count(self, s -> s.isOf(Items.RAW_IRON)) == 0 || count(self, MineCycle::isFuel) > 0,
                    Phase.SMELT);
            case SMELT -> smelt(client, now);
            case TAKE_STICKS -> take(client, s -> s.isOf(Items.STICK),
                    pickaxe(self) >= 0 || count(self, s -> s.isOf(Items.STICK)) >= 2, Phase.TAKE_IRON);
            case TAKE_IRON -> take(client, s -> s.isOf(Items.IRON_INGOT),
                    pickaxe(self) >= 0 || count(self, s -> s.isOf(Items.IRON_INGOT)) >= 3, Phase.CRAFT);
            case CRAFT -> craft(client);
            case STORE_IRON -> store(client, s -> s.isOf(Items.IRON_INGOT), Phase.CHECK);
            case CHECK -> {
                if (free(self) <= 2) fail(client, "інвентар повний, розвантажити нікуди");
                else go(client, Phase.TO_MINE);
            }
        }
        return failure != null && stopped();
    }

    private boolean stopped() {
        String text = "Цикл шахти зупинено: " + failure;
        report.accept(text);
        JsonObject message = new JsonObject();
        message.addProperty("type", "result");
        message.addProperty("text", text);
        BoryaControlClient.reply(message);
        return true;
    }

    private void fail(MinecraftClient client, String reason) {
        failure = reason;
        stopMining();
        BaritoneBridge.execute("stop");
        close(client);
        // з шахти не лишаємо бота під землею
        if (phase == Phase.TO_MINE || phase == Phase.MINE || phase == Phase.SELL) {
            command(client.player, settings.homeCommand);
        }
    }

    private void go(MinecraftClient client, Phase next) {
        close(client);
        phase = next;
        step = 0;
        travel = 0;
        tries = 0;
        target = null;
        tried.clear();
        searched.clear();
        wait = 10;
    }

    private static void close(MinecraftClient client) {
        ClientPlayerEntity self = client.player;
        if (self.currentScreenHandler != self.playerScreenHandler) self.closeHandledScreen();
    }

    private boolean lowHealth(ClientPlayerEntity self) {
        return self.getHealth() + self.getAbsorptionAmount() <= config.retreatHp;
    }

    private static void command(ClientPlayerEntity self, String command) {
        String text = command.replaceFirst("^/", "");
        if (!text.isBlank()) self.networkHandler.sendChatCommand(text);
    }

    private boolean teleport(MinecraftClient client, String command, boolean home) {
        ClientPlayerEntity self = client.player;
        if (step == 0) {
            BaritoneBridge.execute("stop");
            from = self.getEntityPos();
            command(self, command);
            step = 1;
            wait = 160;
            return false;
        }
        step = 0;
        if (self.getEntityPos().distanceTo(from) > 5) return true;
        if (++tries < 3) return false;
        // уже стоїмо вдома біля скрині
        if (home && chest(client, Set.of()) != null) return true;
        fail(client, "телепорт /" + command + " не спрацював");
        return false;
    }

    private void mine(MinecraftClient client, long now) {
        ClientPlayerEntity self = client.player;
        int pick = pickaxe(self);
        if (free(self) <= 1 || pick < 0) {
            stopMining();
            BaritoneBridge.execute("stop");
            go(client, Phase.SELL);
            return;
        }
        if (config.isProtected(self.getX(), self.getZ())) {
            fail(client, "тут приват, не копаю");
            return;
        }
        int gathered = count(self, s -> s.isOf(Items.RAW_IRON) || s.isOf(Items.DIAMOND)) * 100 + free(self);
        if (gathered != progress) {
            progress = gathered;
            progressAt = now;
        } else if (now - progressAt > 12_000) {
            fail(client, "10 хвилин нічого не добуто");
            return;
        }
        if (!mining || now - issuedAt > 1200) {
            Gear.hold(client, pick);
            BaritoneBridge.execute("allowBreak true");
            BaritoneBridge.execute("allowPlace true");
            mining = true;
            issuedAt = now;
            String error = BaritoneBridge.execute(
                    "mine iron_ore deepslate_iron_ore diamond_ore deepslate_diamond_ore");
            if (!error.isEmpty()) fail(client, error);
        }
    }

    private void stopMining() {
        if (!mining && phase != Phase.MINE) return;
        mining = false;
        BaritoneBridge.execute("stop");
        BaritoneBridge.execute("allowBreak false");
        BaritoneBridge.execute("allowPlace false");
    }

    private void sell(MinecraftClient client) {
        ClientPlayerEntity self = client.player;
        ScreenHandler handler = self.currentScreenHandler;
        if (step == 0) {
            close(client);
            command(self, settings.sellCommand);
            step = 1;
            tried.clear();
            wait = 30;
            return;
        }
        if (handler != self.playerScreenHandler) {
            for (int i = handler.slots.size() - 36; i < handler.slots.size(); i++) {
                ItemStack stack = handler.getSlot(i).getStack();
                if (!stack.isEmpty() && !tried.contains(i)
                        && settings.sellItems.contains(Registries.ITEM.getId(stack.getItem()).toString())) {
                    tried.add(i);
                    client.interactionManager.clickSlot(handler.syncId, i, 0, SlotActionType.QUICK_MOVE, self);
                    wait = 4;
                    return;
                }
            }
            String[] slots = settings.sellConfirmSlots.split("[,\\s]+");
            int index = step - 1;
            if (index < slots.length && slots[index].matches("\\d{1,3}")) {
                int slot = Integer.parseInt(slots[index]);
                if (slot < handler.slots.size()) {
                    client.interactionManager.clickSlot(handler.syncId, slot, 0, SlotActionType.PICKUP, self);
                }
                step++;
                wait = 10;
                return;
            }
        }
        go(client, Phase.TO_HOME);
    }

    /** Найближча скриня або бочка поруч, крім пропущених. */
    private BlockPos chest(MinecraftClient client, Set<BlockPos> skip) {
        for (BlockPos pos : BlockPos.iterateOutwards(client.player.getBlockPos(), 8, 4, 8)) {
            BlockState state = client.world.getBlockState(pos);
            if ((state.isOf(Blocks.CHEST) || state.isOf(Blocks.TRAPPED_CHEST) || state.isOf(Blocks.BARREL))
                    && client.world.getBlockEntity(pos) instanceof LootableContainerBlockEntity
                    && !skip.contains(pos)) {
                return pos.toImmutable();
            }
        }
        return null;
    }

    /** Підходить до target і клікає по ньому. */
    private void reach(MinecraftClient client) {
        ClientPlayerEntity self = client.player;
        Vec3d center = Vec3d.ofCenter(target);
        if (++travel > 600) {
            fail(client, "не можу відкрити скриню чи піч");
        } else if (self.getEyePos().squaredDistanceTo(center) > 16) {
            path.accept("goto " + target.getX() + " " + target.getY() + " " + target.getZ());
        } else {
            BaritoneBridge.execute("stop");
            Gear.look(self, center);
            client.interactionManager.interactBlock(self, Hand.MAIN_HAND,
                    new BlockHitResult(center, Direction.UP, target, false));
            wait = 20;
            travel += 20;
        }
    }

    private void store(MinecraftClient client, Predicate<ItemStack> wanted, Phase next) {
        ClientPlayerEntity self = client.player;
        ScreenHandler handler = self.currentScreenHandler;
        if (count(self, wanted) == 0) {
            go(client, next);
            return;
        }
        if (!(handler instanceof GenericContainerScreenHandler)) {
            target = chest(client, full);
            if (target == null) fail(client, "немає скрині з вільним місцем біля /" + settings.homeCommand);
            else reach(client);
            return;
        }
        travel = 0;
        for (int i = handler.slots.size() - 36; i < handler.slots.size(); i++) {
            if (wanted.test(handler.getSlot(i).getStack()) && tried.add(i)) {
                client.interactionManager.clickSlot(handler.syncId, i, 0, SlotActionType.QUICK_MOVE, self);
                wait = 5;
                return;
            }
        }
        // усе спробували, а предмети лишилися: ця скриня повна
        if (target != null) full.add(target);
        tried.clear();
        close(client);
        wait = 10;
    }

    /** Бере потрібне зі скринь; якщо ніде немає, іде далі (помилку дасть піч або крафт). */
    private void take(MinecraftClient client, Predicate<ItemStack> wanted, boolean enough, Phase next) {
        ClientPlayerEntity self = client.player;
        ScreenHandler handler = self.currentScreenHandler;
        if (enough || free(self) == 0) {
            go(client, next);
            return;
        }
        if (!(handler instanceof GenericContainerScreenHandler)) {
            target = chest(client, searched);
            if (target == null) go(client, next);
            else reach(client);
            return;
        }
        travel = 0;
        for (int i = 0; i < handler.slots.size() - 36; i++) {
            if (wanted.test(handler.getSlot(i).getStack())) {
                client.interactionManager.clickSlot(handler.syncId, i, 0, SlotActionType.QUICK_MOVE, self);
                wait = 8;
                return;
            }
        }
        if (target != null) searched.add(target);
        close(client);
        wait = 10;
    }

    private void smelt(MinecraftClient client, long now) {
        ClientPlayerEntity self = client.player;
        ScreenHandler handler = self.currentScreenHandler;
        int raw = count(self, s -> s.isOf(Items.RAW_IRON));
        if (!(handler instanceof AbstractFurnaceScreenHandler)) {
            if (raw == 0 && !furnaceBusy) {
                go(client, Phase.TAKE_STICKS);
                return;
            }
            target = null;
            for (BlockPos pos : BlockPos.iterateOutwards(self.getBlockPos(), 8, 4, 8)) {
                BlockState state = client.world.getBlockState(pos);
                if (state.isOf(Blocks.FURNACE) || state.isOf(Blocks.BLAST_FURNACE)) {
                    target = pos.toImmutable();
                    break;
                }
            }
            if (target == null) fail(client, "немає печі біля /" + settings.homeCommand);
            else reach(client);
            progressAt = now;
            return;
        }
        travel = 0;
        ItemStack input = handler.getSlot(0).getStack();
        ItemStack fuel = handler.getSlot(1).getStack();
        ItemStack output = handler.getSlot(2).getStack();
        if (!input.isEmpty() && !input.isOf(Items.RAW_IRON) || !output.isEmpty() && !output.isOf(Items.IRON_INGOT)) {
            fail(client, "піч зайнята іншими предметами");
        } else if (!output.isEmpty()) {
            if (free(self) == 0) fail(client, "інвентар повний, нікуди забрати злитки");
            else click(client, handler, 2);
        } else if (input.isEmpty() && raw > 0) {
            furnaceBusy = true;
            move(client, handler, s -> s.isOf(Items.RAW_IRON));
        } else if (!input.isEmpty() && fuel.isEmpty() && count(self, MineCycle::isFuel) > 0) {
            move(client, handler, MineCycle::isFuel);
        } else if (input.isEmpty()) {
            furnaceBusy = false;
            go(client, Phase.TAKE_STICKS);
        } else {
            int state = input.getCount();
            if (state != progress) {
                progress = state;
                progressAt = now;
            } else if (now - progressAt > 600) {
                fail(client, "піч не плавить: немає палива");
            }
            wait = 20;
        }
    }

    private void click(MinecraftClient client, ScreenHandler handler, int slot) {
        client.interactionManager.clickSlot(handler.syncId, slot, 0, SlotActionType.QUICK_MOVE, client.player);
        wait = 8;
    }

    private void move(MinecraftClient client, ScreenHandler handler, Predicate<ItemStack> wanted) {
        for (int i = handler.slots.size() - 36; i < handler.slots.size(); i++) {
            if (wanted.test(handler.getSlot(i).getStack())) {
                click(client, handler, i);
                return;
            }
        }
    }

    private void craft(MinecraftClient client) {
        ClientPlayerEntity self = client.player;
        if (craft == null) {
            if (pickaxe(self) >= 0) {
                go(client, Phase.STORE_IRON);
                return;
            }
            note = "";
            craft = new Chores(Chores.Kind.CRAFT, config, path, text -> note = text);
            craft.wantItem("minecraft:iron_pickaxe", 1);
        }
        craft.tick(client);
        if (!craft.done()) return;
        craft = null;
        if (pickaxe(self) < 0) fail(client, "не вдалося скрафтити кирку. " + note);
        else go(client, Phase.STORE_IRON);
    }

    private static boolean isFuel(ItemStack stack) {
        return stack.isOf(Items.COAL) || stack.isOf(Items.CHARCOAL);
    }

    /** Кирка, якою можна добути алмази і яка ще не майже зламана. */
    private static int pickaxe(ClientPlayerEntity self) {
        return Gear.best(self, stack -> {
            Item item = stack.getItem();
            boolean good = item == Items.IRON_PICKAXE || item == Items.DIAMOND_PICKAXE
                    || item == Items.NETHERITE_PICKAXE;
            int left = stack.getMaxDamage() - stack.getDamage();
            return good && left > 32 ? left : 0;
        });
    }

    private static int count(ClientPlayerEntity self, Predicate<ItemStack> wanted) {
        int total = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack stack = self.getInventory().getStack(i);
            if (!stack.isEmpty() && wanted.test(stack)) total += stack.getCount();
        }
        return total;
    }

    private static int free(ClientPlayerEntity self) {
        int free = 0;
        for (int i = 0; i < 36; i++) {
            if (self.getInventory().getStack(i).isEmpty()) free++;
        }
        return free;
    }
}
