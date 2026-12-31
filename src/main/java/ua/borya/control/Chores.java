package ua.borya.control;

import net.minecraft.block.entity.BarrelBlockEntity;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.item.ArrowItem;
import net.minecraft.item.ItemStack;
import net.minecraft.potion.Potion;
import net.minecraft.potion.Potions;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.screen.BrewingStandScreenHandler;
import net.minecraft.block.entity.LootableContainerBlockEntity;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.enums.ChestType;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.projectile.FishingBobberEntity;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.FishingRodItem;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.recipe.RecipeDisplayEntry;
import net.minecraft.recipe.display.ShapedCraftingRecipeDisplay;
import net.minecraft.recipe.display.ShapelessCraftingRecipeDisplay;
import net.minecraft.recipe.display.SlotDisplayContexts;
import net.minecraft.registry.Registries;
import net.minecraft.screen.CraftingScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Мирні заняття бота: підбір речей, риболовля, продаж, лут скринь, крафт. */
final class Chores {
    enum Kind { COLLECT, FISH, SELL, LOOT, CRAFT, MACRO, STORE, BREW, GATHER, SCAN, BRING, SMELT, JOB }

    /** Пам'ять складу: що бот бачив у скрині та коли. */
    private record Seen(List<ItemStack> items, long at) {}

    private static final java.util.Map<BlockPos, Seen> INDEX = new java.util.HashMap<>();
    private static Object indexWorld;
    private int scanned;

    /** Що треба знайти по скринях. */
    private record Need(Predicate<ItemStack> test, int count) {}

    private final Set<BlockPos> searched = new HashSet<>();
    private List<Need> needs = List.of();
    private Kind back;
    private boolean gathered;
    private Brews.Brew recipe;
    private List<Brews.Step> chain = List.of();
    private RegistryEntry<Potion> potion;
    private int form;

    Macro macro;

    private final Config config;
    private final Consumer<String> path;
    private final Consumer<String> report;
    private final Set<BlockPos> looted = new HashSet<>();

    final Kind kind;
    private Kind phase;
    private boolean done;
    private int wait;
    private int step;
    private int attempts;
    private int timer;
    private BlockPos block;
    private Item item;
    private int remaining;

    Chores(Kind kind, Config config, Consumer<String> path, Consumer<String> report) {
        this.kind = kind;
        this.phase = kind;
        this.config = config;
        this.path = path;
        this.report = report;
    }

    /** @return false, якщо такого предмета немає */
    boolean wantItem(String name, int count) {
        Identifier id = Identifier.tryParse(name);
        if (id == null || !Registries.ITEM.containsId(id)) return false;
        item = Registries.ITEM.get(id);
        remaining = count;
        return true;
    }

    boolean done() {
        return done;
    }

    void reset(MinecraftClient client) {
        if (client.player != null && client.player.currentScreenHandler != client.player.playerScreenHandler) {
            client.player.closeHandledScreen();
        }
        step = 0;
        attempts = 0;
        wait = 0;
        timer = 0;
        block = null;
        phase = kind;
        searched.clear();
        mining = false;
        if (macro != null) macro.reset();
    }

    private void finish(MinecraftClient client, String text) {
        reset(client);
        done = true;
        report.accept(text);
    }

    void tick(MinecraftClient client) {
        if (wait > 0) {
            wait--;
            return;
        }
        timer++;
        switch (phase) {
            case COLLECT -> {
                if (!collect(client, 24)) wait = 20;
            }
            case FISH -> fish(client);
            case SELL -> sell(client);
            case LOOT -> loot(client);
            case CRAFT -> craft(client);
            case STORE -> store(client);
            case BREW -> brew(client);
            case GATHER -> gather(client);
            case SCAN -> scan(client);
            case BRING -> bring(client);
            case SMELT -> smelt(client);
            case JOB -> job(client);
            case MACRO -> {
                if (macro.tick(client)) {
                    done = true;
                }
            }
        }
    }

    /** Біжить до найближчого предмета на землі. */
    boolean collect(MinecraftClient client, double radius) {
        ClientPlayerEntity self = client.player;
        if (self.getInventory().getEmptySlot() < 0) return false;
        ItemEntity nearest = null;
        for (Entity entity : client.world.getEntities()) {
            if (entity instanceof ItemEntity drop && self.distanceTo(drop) <= radius
                    && (nearest == null || self.squaredDistanceTo(drop) < self.squaredDistanceTo(nearest))) {
                nearest = drop;
            }
        }
        if (nearest == null) return false;
        path.accept("goto " + nearest.getBlockX() + " " + nearest.getBlockY() + " " + nearest.getBlockZ());
        return true;
    }

    private void fish(MinecraftClient client) {
        ClientPlayerEntity self = client.player;
        if (config.autoSell && !config.sellCommand.isBlank() && freeSlots(self) <= 2) {
            phase = Kind.SELL;
            step = 0;
            return;
        }
        if (!(self.getMainHandStack().getItem() instanceof FishingRodItem)) {
            if (!Gear.hold(client, Gear.best(self, s -> s.getItem() instanceof FishingRodItem ? 1 : 0))) {
                finish(client, "Немає вудки, не можу рибалити");
            }
            wait = 5;
            return;
        }
        FishingBobberEntity hook = self.fishHook;
        if (hook == null) {
            Vec3d water = water(client);
            if (water == null) {
                finish(client, "Поруч немає води");
                return;
            }
            Gear.look(self, water.add(0, 1.0, 0));
            client.interactionManager.interactItem(self, Hand.MAIN_HAND);
            timer = 0;
            wait = 40;
        } else if ((hook.isTouchingWater() && hook.getVelocity().y < -0.2) || timer > 1200
                || (timer > 100 && !hook.isTouchingWater())) {
            client.interactionManager.interactItem(self, Hand.MAIN_HAND);
            wait = 30;
        }
    }

    private static Vec3d water(MinecraftClient client) {
        BlockPos origin = client.player.getBlockPos();
        for (BlockPos pos : BlockPos.iterateOutwards(origin, 7, 4, 7)) {
            if (pos.getSquaredDistance(origin) >= 9 && client.world.getFluidState(pos).isOf(Fluids.WATER)
                    && client.world.getBlockState(pos.up()).isAir()) {
                return Vec3d.ofCenter(pos);
            }
        }
        return null;
    }

    private static int freeSlots(ClientPlayerEntity self) {
        int free = 0;
        for (int i = 0; i < 36; i++) {
            if (self.getInventory().getStack(i).isEmpty()) free++;
        }
        return free;
    }

    /** Команда відкриває меню сервера, далі клікаємо задані слоти. */
    private void sell(MinecraftClient client) {
        ClientPlayerEntity self = client.player;
        ScreenHandler handler = self.currentScreenHandler;
        if (config.sellCommand.isBlank()) {
            finish(client, "Не задана команда продажу");
            return;
        }
        if (step == 0) {
            self.networkHandler.sendChatCommand(config.sellCommand.replaceFirst("^/", ""));
            step = 1;
            timer = 0;
            wait = 10;
            return;
        }
        String[] slots = config.sellSlots.split("[,\\s]+");
        if (step == 1 && handler == self.playerScreenHandler) {
            if (timer > 60) finish(client, "Меню продажу не відкрилося");
            return;
        }
        int index = step - 1;
        if (index < slots.length && handler != self.playerScreenHandler) {
            try {
                int slot = Integer.parseInt(slots[index]);
                if (slot >= 0 && slot < handler.slots.size()) {
                    client.interactionManager.clickSlot(handler.syncId, slot, 0, SlotActionType.PICKUP, self);
                }
            } catch (NumberFormatException ignored) {
                // порожнє поле слотів: лише виконуємо команду
            }
            step++;
            wait = 10;
            return;
        }
        if (kind == Kind.FISH) {
            reset(client);
            report.accept("Продав рибу, рибалю далі");
            wait = 40;
        } else {
            finish(client, "Продаж виконано");
        }
    }

    /** Підходить до блоку; true, коли вже можна клікати. */
    private boolean approach(MinecraftClient client) {
        if (client.player.getEyePos().squaredDistanceTo(Vec3d.ofCenter(block)) <= 19) {
            BaritoneBridge.execute("stop");
            return true;
        }
        BlockPos stand = standing(client, block);
        if (stand != null) path.accept("goto " + stand.getX() + " " + stand.getY() + " " + stand.getZ());
        return false;
    }

    /** Найближча до бота вільна клітинка, з якої можна дотягнутися до блоку. */
    private static BlockPos standing(MinecraftClient client, BlockPos target) {
        BlockPos best = null;
        for (BlockPos pos : BlockPos.iterate(target.add(-2, -3, -2), target.add(2, 1, 2))) {
            if (!passable(client, pos) || !passable(client, pos.up()) || passable(client, pos.down())
                    || client.world.getFluidState(pos).isOf(Fluids.LAVA)
                    || Vec3d.ofBottomCenter(pos).add(0, 1.6, 0).squaredDistanceTo(Vec3d.ofCenter(target)) > 18) continue;
            if (best == null || pos.getSquaredDistance(client.player.getBlockPos())
                    < best.getSquaredDistance(client.player.getBlockPos())) {
                best = pos.toImmutable();
            }
        }
        return best;
    }

    private static boolean passable(MinecraftClient client, BlockPos pos) {
        return client.world.getBlockState(pos).getCollisionShape(client.world, pos).isEmpty();
    }

    private void open(MinecraftClient client) {
        Gear.look(client.player, Vec3d.ofCenter(block));
        client.interactionManager.interactBlock(client.player, Hand.MAIN_HAND,
                new BlockHitResult(Vec3d.ofCenter(block), Direction.UP, block, false));
    }

    private BlockPos find(MinecraftClient client, Predicate<BlockPos> wanted) {
        for (BlockPos pos : BlockPos.iterateOutwards(client.player.getBlockPos(), 24, 8, 24)) {
            if (wanted.test(pos)) return pos.toImmutable();
        }
        return null;
    }

    private void loot(MinecraftClient client) {
        ClientPlayerEntity self = client.player;
        ScreenHandler handler = self.currentScreenHandler;
        if (handler != self.playerScreenHandler) {
            int size = handler.slots.size() - 36;
            while (step < size && !handler.getSlot(step).hasStack()) step++;
            if (step < size && self.getInventory().getEmptySlot() >= 0) {
                client.interactionManager.clickSlot(handler.syncId, step++, 0, SlotActionType.QUICK_MOVE, self);
                wait = 3;
            } else {
                remember(client, handler);
                self.closeHandledScreen();
                if (block != null) looted.add(block);
                attempts = 0;
                block = null;
                step = 0;
                wait = 10;
            }
            return;
        }
        if (self.getInventory().getEmptySlot() < 0) {
            finish(client, "Інвентар повний");
            return;
        }
        if (block == null) {
            block = find(client, pos -> {
                BlockEntity entity = client.world.getBlockEntity(pos);
                return entity instanceof LootableContainerBlockEntity && !looted.contains(pos);
            });
            timer = 0;
            if (block == null) finish(client, "Скрині поруч обшукані");
            return;
        }
        if (timer > 600) {
            looted.add(block);
            block = null;
        } else if (approach(client)) {
            // якщо скриня не відкрилася, не застрягаємо на ній
            if (++attempts > 3) {
                looted.add(block);
                block = null;
                attempts = 0;
                return;
            }
            step = 0;
            open(client);
            wait = 20;
        }
    }

    private void craft(MinecraftClient client) {
        ClientPlayerEntity self = client.player;
        ScreenHandler handler = self.currentScreenHandler;
        var context = SlotDisplayContexts.createParameters(client.world);
        List<RecipeDisplayEntry> recipes = new ArrayList<>();
        // клієнт знає лише рецепти, відкриті в книзі рецептів
        for (var collection : self.getRecipeBook().getOrderedResults()) {
            for (RecipeDisplayEntry entry : collection.getAllRecipes()) {
                boolean crafting = entry.display() instanceof ShapedCraftingRecipeDisplay
                        || entry.display() instanceof ShapelessCraftingRecipeDisplay;
                if (crafting && entry.display().result().getStacks(context).stream().anyMatch(s -> s.isOf(item))) {
                    recipes.add(entry);
                }
            }
        }
        if (recipes.isEmpty()) {
            finish(client, "Боту ще не відкритий рецепт цього предмета");
            return;
        }
        boolean table = handler instanceof CraftingScreenHandler;
        if (recipes.stream().noneMatch(Chores::small) && !table) {
            if (block == null) {
                block = find(client, pos -> client.world.getBlockState(pos).isOf(Blocks.CRAFTING_TABLE));
                if (block == null) finish(client, "Поруч немає верстака");
                timer = 0;
            } else if (timer > 600) {
                finish(client, "Не можу дійти до верстака");
            } else if (approach(client)) {
                open(client);
                wait = 20;
            }
            return;
        }
        List<RecipeDisplayEntry> usable = recipes.stream().filter(entry -> table || small(entry)).toList();
        if (!gathered && step == 0) {
            var requirements = usable.get(0).craftingRequirements();
            if (requirements.isPresent()) {
                var result = usable.get(0).display().result().getStacks(context);
                int per = result.isEmpty() ? 1 : Math.max(1, result.get(0).getCount());
                int times = (remaining + per - 1) / per;
                List<Need> wanted = requirements.get().stream().map(i -> new Need(i::test, times)).toList();
                if (!missing(self, wanted).isEmpty()) {
                    startGather(client, wanted);
                    return;
                }
            }
        }
        // кожен крок: спробувати рецепт, потім забрати результат зі слота 0
        if (step % 2 == 0) {
            client.interactionManager.clickRecipe(handler.syncId, usable.get((step / 2) % usable.size()).id(), false);
            step++;
            wait = 10;
        } else if (handler.getSlot(0).getStack().isOf(item)) {
            int made = handler.getSlot(0).getStack().getCount();
            client.interactionManager.clickSlot(handler.syncId, 0, 0, SlotActionType.QUICK_MOVE, self);
            remaining -= made;
            step = 0;
            wait = 10;
            if (remaining <= 0) finish(client, "Скрафтив " + Registries.ITEM.getId(item).getPath());
        } else if (++step / 2 >= usable.size()) {
            finish(client, "Не вистачає матеріалів");
        }
    }

    /** Чи влізе рецепт у сітку 2x2 інвентарю. */
    private static boolean small(RecipeDisplayEntry entry) {
        if (entry.display() instanceof ShapedCraftingRecipeDisplay shaped) {
            return shaped.width() <= 2 && shaped.height() <= 2;
        }
        return entry.display() instanceof ShapelessCraftingRecipeDisplay shapeless
                && shapeless.ingredients().size() <= 4;
    }

    // ---------- пошук по скринях, складання, зілля ----------

    /** Чого ще не вистачає в інвентарі. */
    private static List<Need> missing(ClientPlayerEntity self, List<Need> wanted) {
        int[] left = new int[36];
        for (int i = 0; i < 36; i++) left[i] = self.getInventory().getStack(i).getCount();
        List<Need> result = new ArrayList<>();
        for (Need need : wanted) {
            int rest = need.count();
            for (int i = 0; i < 36 && rest > 0; i++) {
                if (left[i] == 0 || !need.test().test(self.getInventory().getStack(i))) continue;
                int used = Math.min(left[i], rest);
                left[i] -= used;
                rest -= used;
            }
            if (rest > 0) result.add(new Need(need.test(), rest));
        }
        return result;
    }

    private boolean isStorage(MinecraftClient client, BlockPos pos) {
        BlockEntity entity = client.world.getBlockEntity(pos);
        return (entity instanceof ChestBlockEntity || entity instanceof BarrelBlockEntity
                || entity instanceof ShulkerBoxBlockEntity) && !searched.contains(pos);
    }

    /** Свіжий запис про скриню або null. */
    private static Seen seen(MinecraftClient client, BlockPos pos) {
        if (indexWorld != client.world) {
            indexWorld = client.world;
            INDEX.clear();
        }
        Seen seen = INDEX.get(pos);
        return seen == null || System.currentTimeMillis() - seen.at() > 300_000 ? null : seen;
    }

    /** Спершу скриня, де точно є потрібне; потім ще не переглянута. Решту пропускаємо. */
    private BlockPos chest(MinecraftClient client, Predicate<List<ItemStack>> useful, String kind) {
        // спершу позначені скрині будь-якого виду, де точно є потрібне; тоді непереглянуті свого виду
        List<BlockPos> marked = new ArrayList<>(marked(client, kind));
        for (String other : KINDS) {
            // складаючи лут, у чужі за видом скрині не ходимо
            if (!other.equals(kind) && phase != Kind.STORE) marked.addAll(marked(client, other));
        }
        for (BlockPos pos : marked) {
            if (!isStorage(client, pos)) continue;
            Seen seen = seen(client, pos);
            if (seen != null && useful.test(seen.items())) return pos;
        }
        for (BlockPos pos : marked) {
            if (isStorage(client, pos) && seen(client, pos) == null) return pos;
        }
        BlockPos known = find(client, pos -> {
            if (!isStorage(client, pos) || label(pos) != null) return false;
            Seen seen = seen(client, pos);
            return seen != null && useful.test(seen.items());
        });
        return known != null ? known
                : find(client, pos -> isStorage(client, pos) && label(pos) == null && seen(client, pos) == null);
    }

    private String label(BlockPos pos) {
        String at = pos.getX() + " " + pos.getY() + " " + pos.getZ() + " ";
        for (String chest : config.chests) {
            if (chest.startsWith(at)) return chest.substring(at.length());
        }
        return null;
    }

    /** Позначені скрині цього виду, найближчі спершу. */
    private List<BlockPos> marked(MinecraftClient client, String kind) {
        List<BlockPos> result = new ArrayList<>();
        for (String chest : config.chests) {
            String[] p = chest.split(" ");
            if (!p[3].equals(kind)) continue;
            BlockPos pos = new BlockPos(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
            if (pos.getSquaredDistance(client.player.getBlockPos()) < 96 * 96) result.add(pos);
        }
        result.sort(java.util.Comparator.comparingDouble(pos -> pos.getSquaredDistance(client.player.getBlockPos())));
        return result;
    }

    private static final String[] KINDS = {"potions", "fuel", "blocks", "wood", "farm", "storage"};

    private static boolean ingredient(ItemStack stack) {
        return stack.isOf(Items.NETHER_WART) || stack.isOf(Items.BLAZE_POWDER) || stack.isOf(Items.BLAZE_ROD)
                || stack.isOf(Items.GLISTERING_MELON_SLICE) || stack.isOf(Items.SUGAR) || stack.isOf(Items.MAGMA_CREAM)
                || stack.isOf(Items.GHAST_TEAR) || stack.isOf(Items.REDSTONE) || stack.isOf(Items.GLOWSTONE_DUST)
                || stack.isOf(Items.GUNPOWDER) || stack.isOf(Items.DRAGON_BREATH) || stack.isOf(Items.GLASS_BOTTLE)
                || stack.isOf(Items.SPIDER_EYE) || stack.isOf(Items.FERMENTED_SPIDER_EYE)
                || stack.isOf(Items.GOLDEN_CARROT) || stack.isOf(Items.RABBIT_FOOT) || stack.isOf(Items.PUFFERFISH)
                || stack.isOf(Items.PHANTOM_MEMBRANE);
    }

    /** До якої скрині належить предмет. */
    private static String category(ItemStack stack) {
        if (stack.isOf(Items.COAL) || stack.isOf(Items.CHARCOAL) || stack.isOf(Items.COAL_BLOCK)) return "fuel";
        if (ingredient(stack)) return "potions";
        if (stack.isIn(ItemTags.LOGS) || stack.isIn(ItemTags.PLANKS) || stack.isOf(Items.STICK)) return "wood";
        if (crop(stack)) return "farm";
        if (stack.getItem() instanceof net.minecraft.item.BlockItem) return "blocks";
        return "storage";
    }

    /** Чи лишилася ще не відвідана скриня цього виду. */
    private boolean open(MinecraftClient client, String kind, BlockPos except) {
        return marked(client, kind).stream().anyMatch(pos -> !pos.equals(except) && isStorage(client, pos));
    }

    private boolean loot(ItemStack stack) {
        return !stack.isEmpty() && (!keep(stack) || crop(stack) && farmExists()
                || ingredient(stack) && config.chests.stream().anyMatch(chest -> chest.endsWith(" potions")));
    }

    private static boolean crop(ItemStack stack) {
        return stack.isOf(Items.WHEAT) || stack.isOf(Items.WHEAT_SEEDS) || stack.isOf(Items.CARROT)
                || stack.isOf(Items.POTATO) || stack.isOf(Items.BEETROOT) || stack.isOf(Items.BEETROOT_SEEDS)
                || stack.isOf(Items.SUGAR_CANE) || stack.isOf(Items.PUMPKIN) || stack.isOf(Items.MELON_SLICE)
                || stack.isOf(Items.NETHER_WART) || stack.isOf(Items.BAMBOO) || stack.isOf(Items.CACTUS);
    }


    private void remember(MinecraftClient client, ScreenHandler handler) {
        if (block == null) return;
        List<ItemStack> items = new ArrayList<>();
        for (int i = 0; i < handler.slots.size() - 36; i++) items.add(handler.getSlot(i).getStack().copy());
        seen(client, block);
        Seen seen = new Seen(items, System.currentTimeMillis());
        INDEX.put(block, seen);
        // друга половина подвійної скрині має той самий вміст
        var state = client.world.getBlockState(block);
        if (state.getBlock() instanceof ChestBlock && state.get(ChestBlock.CHEST_TYPE) != ChestType.SINGLE) {
            BlockPos other = block.offset(ChestBlock.getFacing(state));
            INDEX.put(other, seen);
            searched.add(other);
        }
    }

    /** Обходить усі скрині поруч один раз і запам'ятовує вміст. */
    private void scan(MinecraftClient client) {
        ScreenHandler handler = client.player.currentScreenHandler;
        if (handler != client.player.playerScreenHandler) {
            remember(client, handler);
            scanned++;
            leave(client);
            return;
        }
        if (block == null) {
            block = find(client, pos -> isStorage(client, pos));
            timer = 0;
            attempts = 0;
            if (block == null) {
                finish(client, "Проскановано скринь: " + scanned);
                return;
            }
        }
        visit(client);
    }

    /** Йде до вибраної скрині та відкриває її. */
    private void visit(MinecraftClient client) {
        if (timer > 600 || attempts > 3) {
            searched.add(block);
            block = null;
        } else if (approach(client)) {
            attempts++;
            step = 0;
            open(client);
            wait = 20;
        }
    }

    private void leave(MinecraftClient client) {
        client.player.closeHandledScreen();
        if (block != null) searched.add(block);
        block = null;
        step = 0;
        attempts = 0;
        wait = 8;
    }

    private void startGather(MinecraftClient client, List<Need> wanted) {
        if (client.player.currentScreenHandler != client.player.playerScreenHandler) {
            client.player.closeHandledScreen();
        }
        needs = wanted;
        back = phase;
        phase = Kind.GATHER;
        searched.clear();
        block = null;
        step = 0;
        attempts = 0;
        timer = 0;
        wait = 5;
    }

    private void gather(MinecraftClient client) {
        ClientPlayerEntity self = client.player;
        ScreenHandler handler = self.currentScreenHandler;
        List<Need> rest = missing(self, needs);
        if (handler != self.playerScreenHandler) {
            for (int i = 0; i < handler.slots.size() - 36 && self.getInventory().getEmptySlot() >= 0; i++) {
                ItemStack stack = handler.getSlot(i).getStack();
                if (!stack.isEmpty() && rest.stream().anyMatch(need -> need.test().test(stack))) {
                    client.interactionManager.clickSlot(handler.syncId, i, 0, SlotActionType.QUICK_MOVE, self);
                    wait = 4;
                    return;
                }
            }
            remember(client, handler);
            leave(client);
            return;
        }
        if (!rest.isEmpty() && block == null) {
            block = chest(client, items -> items.stream()
                    .anyMatch(stack -> !stack.isEmpty() && rest.stream().anyMatch(need -> need.test().test(stack))),
                    back == Kind.BREW ? "potions" : "storage");
            timer = 0;
            attempts = 0;
        }
        if (rest.isEmpty() || block == null || self.getInventory().getEmptySlot() < 0) {
            phase = back;
            gathered = true;
            searched.clear();
            block = null;
            step = 0;
            timer = 0;
            return;
        }
        visit(client);
    }

    /** Що ще треба віддати замовнику. */
    private final java.util.Map<Item, Integer> order = new java.util.LinkedHashMap<>();

    /** @param list "предмет кількість;предмет кількість" */
    boolean wantList(String list) {
        for (String entry : list.split(";")) {
            String[] p = entry.strip().split(" ");
            Identifier id = p.length == 2 ? Identifier.tryParse(p[0]) : null;
            if (id != null && Registries.ITEM.containsId(id) && p[1].matches("[1-9]\\d{0,5}")) {
                order.put(Registries.ITEM.get(id), Integer.parseInt(p[1]));
            }
        }
        return !order.isEmpty();
    }

    private String rest() {
        StringBuilder text = new StringBuilder();
        order.forEach((type, n) -> text.append(text.isEmpty() ? "" : ", ")
                .append(new ItemStack(type).getName().getString()).append(" x").append(n));
        return text.length() > 120 ? text.substring(0, 120) + "..." : text.toString();
    }

    /** Набирає зі скринь, несе замовнику, повторює, поки є що нести. */
    private void bring(MinecraftClient client) {
        ClientPlayerEntity self = client.player;
        if (!gathered) {
            List<Need> wanted = new ArrayList<>();
            order.forEach((type, n) -> wanted.add(new Need(stack -> stack.isOf(type), n)));
            startGather(client, wanted);
            return;
        }
        if (order.isEmpty()) {
            finish(client, "Приніс усе");
            return;
        }
        boolean carrying = false;
        for (int i = 0; i < 36; i++) carrying |= order.containsKey(self.getInventory().getStack(i).getItem());
        if (!carrying) {
            // щойно віддали все, що несли: пробуємо набрати ще
            if (step > 0) {
                step = 0;
                gathered = false;
                return;
            }
            finish(client, "Не знайшов у скринях: " + rest());
            return;
        }
        Entity owner = null;
        for (var player : client.world.getPlayers()) {
            if (player != self && player.getGameProfile().name().equalsIgnoreCase(config.owner)) owner = player;
        }
        if (owner == null) {
            report.accept("Набрав, але не бачу вас. Натисніть «ТПА боти»");
            wait = 100;
            return;
        }
        if (self.distanceTo(owner) > 3 || !self.canSee(owner)) {
            path.accept("goto " + owner.getBlockX() + " " + owner.getBlockY() + " " + owner.getBlockZ());
            wait = 10;
            return;
        }
        BaritoneBridge.execute("stop");
        Gear.look(self, owner.getEntityPos().add(0, 0.4, 0));
        // спершу повертаємось обличчям, кидаємо наступним заходом
        if (step++ == 0) {
            wait = 5;
            return;
        }
        for (int i = 0; i < 36; i++) {
            ItemStack stack = self.getInventory().getStack(i);
            Integer left = order.get(stack.getItem());
            if (left == null) continue;
            Item type = stack.getItem();
            int slot = i < 9 ? 36 + i : i;
            int count = stack.getCount();
            if (count <= left) {
                client.interactionManager.clickSlot(self.playerScreenHandler.syncId, slot, 1, SlotActionType.THROW, self);
                left -= count;
            } else {
                for (int n = left; n > 0; n--) {
                    client.interactionManager.clickSlot(self.playerScreenHandler.syncId, slot, 0, SlotActionType.THROW, self);
                }
                left = 0;
            }
            if (left == 0) order.remove(type);
            else order.put(type, left);
            wait = 3;
            return;
        }
        step = 0;
        if (order.isEmpty()) {
            finish(client, "Приніс усе");
            return;
        }
        gathered = false;
        wait = 20;
    }

    /** вмикає та вимикає ламання блоків у Baritone */
    Consumer<Boolean> dig = allow -> {};

    private Item input;
    private int amount;
    private int made;

    boolean wantSmelt(String name, int count) {
        Identifier id = Identifier.tryParse(name);
        if (id == null || !Registries.ITEM.containsId(id)) return false;
        input = Registries.ITEM.get(id);
        amount = count;
        return true;
    }

    private static int slotWith(ScreenHandler handler, Predicate<ItemStack> wanted) {
        for (int i = handler.slots.size() - 36; i < handler.slots.size(); i++) {
            if (wanted.test(handler.getSlot(i).getStack())) return i;
        }
        return -1;
    }

    /** Бере сировину та вугілля зі скринь і переплавляє в печі поруч. */
    private void smelt(MinecraftClient client) {
        ClientPlayerEntity self = client.player;
        ScreenHandler handler = self.currentScreenHandler;
        Predicate<ItemStack> raw = stack -> stack.isOf(input);
        Predicate<ItemStack> fuel = stack -> stack.isOf(Items.COAL) || stack.isOf(Items.CHARCOAL);
        if (!gathered) {
            startGather(client, List.of(new Need(raw, amount), new Need(fuel, (amount + 7) / 8)));
            return;
        }
        if (handler instanceof net.minecraft.screen.AbstractFurnaceScreenHandler furnace) {
            timer = 0;
            wait = 5;
            ItemStack output = furnace.getSlot(2).getStack();
            if (!output.isEmpty()) {
                if (self.getInventory().getEmptySlot() < 0) {
                    finish(client, "Інвентар повний, переплавив " + made);
                    return;
                }
                made += output.getCount();
                client.interactionManager.clickSlot(furnace.syncId, 2, 0, SlotActionType.QUICK_MOVE, self);
                return;
            }
            boolean loaded = furnace.getSlot(0).hasStack();
            if (!loaded) {
                int slot = slotWith(furnace, raw);
                if (slot < 0 || made >= amount) {
                    finish(client, "Переплавив: " + made);
                } else {
                    client.interactionManager.clickSlot(furnace.syncId, slot, 0, SlotActionType.QUICK_MOVE, self);
                }
                return;
            }
            if (!furnace.getSlot(1).hasStack() && !furnace.isBurning()) {
                int slot = slotWith(furnace, fuel);
                if (slot < 0) {
                    finish(client, "Немає вугілля, переплавив " + made);
                } else {
                    client.interactionManager.clickSlot(furnace.syncId, slot, 0, SlotActionType.QUICK_MOVE, self);
                }
                return;
            }
            wait = 20;
            return;
        }
        if (block == null) {
            if (Gear.count(self, input) < 0) {
                finish(client, made > 0 ? "Переплавив: " + made : "Немає що переплавляти");
                return;
            }
            block = find(client, pos -> !searched.contains(pos) && client.world.getBlockEntity(pos)
                    instanceof net.minecraft.block.entity.AbstractFurnaceBlockEntity);
            timer = 0;
            attempts = 0;
            if (block == null) {
                finish(client, "Поруч немає печі");
                return;
            }
        }
        visit(client);
    }

    private Block ore;
    private Item drop;
    private int quota;
    private int total;
    private int delivered;
    private int carried;
    private String travel = "";
    private String home = "";
    private int stage;
    private boolean mining;
    private Vec3d from;
    private Vec3d mineSpot;
    private boolean selling;
    private int base;
    private int lastHave;
    private int stale;

    /** @param order "блок|за раз|всього|команда телепорту|команда додому" */
    boolean wantJob(String order) {
        String[] p = order.split("\\|", -1);
        Identifier id = p.length == 5 || p.length == 6 ? Identifier.tryParse(p[0]) : null;
        if (id == null || !Registries.BLOCK.containsId(id)
                || p[3].matches("(?i)(l|log|login|reg|register)( .*)?")
                || p[4].matches("(?i)(l|log|login|reg|register)( .*)?")) return false;
        ore = Registries.BLOCK.get(id);
        String name = id.getPath().replace("deepslate_", "");
        String dropped = switch (name) {
            case "stone" -> "cobblestone";
            case "deepslate" -> "cobbled_deepslate";
            case "clay" -> "clay_ball";
            case "iron_ore" -> "raw_iron";
            case "gold_ore" -> "raw_gold";
            case "copper_ore" -> "raw_copper";
            case "coal_ore" -> "coal";
            case "diamond_ore" -> "diamond";
            case "emerald_ore" -> "emerald";
            case "redstone_ore" -> "redstone";
            case "lapis_ore" -> "lapis_lazuli";
            default -> id.getPath();
        };
        drop = Registries.ITEM.get(Identifier.ofVanilla(dropped));
        quota = Integer.parseInt(p[1]);
        total = Integer.parseInt(p[2]);
        travel = p[3].strip();
        home = p[4].strip();
        // шостий елемент "sell": замість дому - команда продажу
        selling = p.length == 6;
        return true;
    }

    private int holding(ClientPlayerEntity self) {
        int count = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack stack = self.getInventory().getStack(i);
            if (stack.isOf(drop)) count += stack.getCount();
        }
        return count;
    }

    private void halt() {
        BaritoneBridge.execute("stop");
        dig.accept(false);
        mining = false;
    }

    /** Телепорт, норма, додому, скласти в скрині й по новому колу. */
    private void job(MinecraftClient client) {
        ClientPlayerEntity self = client.player;
        switch (stage) {
            case 0 -> {
                halt();
                from = self.getEntityPos();
                if (!travel.isEmpty()) {
                    self.networkHandler.sendChatCommand(travel);
                    wait = 160;
                }
                stage = 1;
            }
            case 1 -> {
                // якщо телепорт не спрацював, бот інакше почав би копати вашу базу
                if (!travel.isEmpty() && self.getEntityPos().distanceTo(from) < 30) {
                    finish(client, "Телепорт /" + travel + " не спрацював, не копаю");
                    return;
                }
                mineSpot = self.getEntityPos();
                timer = 0;
                stale = 0;
                base = selling ? holding(self) : 0;
                stage = 2;
            }
            case 2 -> {
                if (self.getEntityPos().distanceTo(mineSpot) > 200) {
                    stage = 0;
                    return;
                }
                if (config.isProtected(self.getX(), self.getZ())) {
                    halt();
                    finish(client, "Тут приват, не копаю");
                    return;
                }
                if (Gear.best(self, stack -> stack.isIn(ItemTags.PICKAXES) ? 1 : 0) < 0
                        && ore.getDefaultState().isToolRequired()) {
                    halt();
                    finish(client, "Немає кирки");
                    return;
                }
                int have = holding(self) - base;
                if (have != lastHave) {
                    lastHave = have;
                    stale = 0;
                } else if (++stale > 180) {
                    halt();
                    finish(client, "Три хвилини нічого не добув: тут немає " + Registries.BLOCK.getId(ore).getPath());
                    return;
                }
                if (have >= Math.min(quota, total - delivered) || self.getInventory().getEmptySlot() < 0 && have > 0) {
                    halt();
                    carried = have;
                    stage = 3;
                    return;
                }
                if (self.getInventory().getEmptySlot() < 0) {
                    halt();
                    finish(client, "Інвентар зайнятий іншими речами");
                    return;
                }
                if (!mining || timer > 60) {
                    dig.accept(true);
                    BaritoneBridge.execute("allowInventory true");
                    String error = BaritoneBridge.execute("mine " + Registries.BLOCK.getId(ore).getPath());
                    if (!error.isEmpty()) {
                        finish(client, error);
                        return;
                    }
                    mining = true;
                    timer = 0;
                }
                wait = 20;
            }
            case 3 -> {
                if (selling) {
                    self.networkHandler.sendChatCommand(home);
                    wait = 60;
                    delivered += carried;
                    base = holding(self);
                    mineSpot = self.getEntityPos();
                    stale = 0;
                    report.accept("Добув і продав: " + delivered);
                    stage = delivered >= total ? 7 : 2;
                    return;
                }
                from = self.getEntityPos();
                if (!home.isEmpty()) {
                    self.networkHandler.sendChatCommand(home);
                    wait = 160;
                }
                stage = 4;
            }
            case 4 -> {
                if (!home.isEmpty() && self.getEntityPos().distanceTo(from) < 30) {
                    finish(client, "Телепорт /" + home + " не спрацював");
                    return;
                }
                stage = 5;
            }
            case 5 -> {
                block = null;
                searched.clear();
                phase = Kind.STORE;
            }
            case 7 -> finish(client, "Фарм завершено: " + delivered);
            default -> {
                delivered += carried;
                report.accept("Приніс " + delivered + " з " + total);
                if (delivered >= total) {
                    finish(client, "Норму виконано: " + delivered);
                    return;
                }
                stage = 0;
            }
        }
    }

    /** Скільки предмета бачили в скринях (після сканування). */
    static int known(Item type) {
        java.util.Set<Seen> chests = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        chests.addAll(INDEX.values());
        int count = 0;
        for (Seen seen : chests) {
            for (ItemStack stack : seen.items()) {
                if (stack.isOf(type)) count += stack.getCount();
            }
        }
        return count;
    }

    /** Те, що бот лишає собі. */
    private static boolean keep(ItemStack stack) {
        return stack.get(DataComponentTypes.FOOD) != null || stack.isIn(ItemTags.SWORDS) || stack.isIn(ItemTags.AXES)
                || stack.isIn(ItemTags.PICKAXES) || stack.isIn(ItemTags.SHOVELS) || stack.isIn(ItemTags.HOES)
                || stack.getItem() instanceof ArrowItem || stack.isOf(Items.BOW) || stack.isOf(Items.CROSSBOW)
                || stack.isOf(Items.SHIELD) || stack.isOf(Items.TOTEM_OF_UNDYING) || stack.isOf(Items.FISHING_ROD)
                || stack.isOf(Items.POTION) || stack.isOf(Items.SPLASH_POTION) || stack.isOf(Items.LINGERING_POTION);
    }


    private boolean farmExists() {
        return config.chests.stream().anyMatch(chest -> chest.endsWith(" farm"));
    }

    private void store(MinecraftClient client) {
        ClientPlayerEntity self = client.player;
        ScreenHandler handler = self.currentScreenHandler;
        if (handler != self.playerScreenHandler) {
            int size = handler.slots.size() - 36;
            // кожен слот пробуємо один раз: повна скриня не зациклить бота
            while (size + step < handler.slots.size()) {
                int slot = size + step++;
                ItemStack stack = handler.getSlot(slot).getStack();
                // кожна позначена скриня приймає своє; решта - на склад
                String here = block == null ? null : label(block);
                String wanted = stack.isEmpty() ? "" : category(stack);
                boolean fits = wanted.equals(here)
                        || (here == null || here.equals("storage")) && !open(client, wanted, block);
                if (loot(stack) && fits) {
                    client.interactionManager.clickSlot(handler.syncId, slot, 0, SlotActionType.QUICK_MOVE, self);
                    wait = 4;
                    return;
                }
            }
            remember(client, handler);
            leave(client);
            return;
        }
        ItemStack first = null;
        for (int i = 0; i < 36 && first == null; i++) {
            if (loot(self.getInventory().getStack(i))) first = self.getInventory().getStack(i);
        }
        if (first == null) {
            if (kind == Kind.JOB) {
                phase = Kind.JOB;
                stage = 6;
                block = null;
                searched.clear();
                return;
            }
            finish(client, "Склав лут у скрині");
            return;
        }
        if (block == null) {
            Predicate<List<ItemStack>> space = items -> items.stream().anyMatch(ItemStack::isEmpty);
            String wanted = category(first);
            block = chest(client, space, open(client, wanted, null) ? wanted : "storage");
            timer = 0;
            attempts = 0;
            if (block == null) {
                finish(client, "Поруч немає скрині з місцем");
                return;
            }
        }
        visit(client);
    }

    /** @return false, якщо такого зілля не буває */
    boolean wantPotion(String name, String wantedForm, String variant) {
        recipe = Brews.ALL.get(name);
        if (recipe == null) return false;
        chain = new ArrayList<>(recipe.steps());
        potion = recipe.base();
        if (!variant.equals("normal")) {
            boolean longer = variant.equals("long");
            potion = longer ? recipe.longer() : recipe.stronger();
            if (potion == null) return false;
            chain.add(new Brews.Step(recipe.base(), longer ? Items.REDSTONE : Items.GLOWSTONE_DUST, potion));
        }
        form = wantedForm.equals("lingering") ? 2 : wantedForm.equals("splash") ? 1 : 0;
        return true;
    }

    private static boolean isPotion(ItemStack stack, RegistryEntry<Potion> wanted) {
        var contents = stack.get(DataComponentTypes.POTION_CONTENTS);
        return contents != null && contents.matches(wanted);
    }

    private static boolean water(ItemStack stack) {
        return stack.isOf(Items.POTION) && isPotion(stack, Potions.WATER);
    }

    /** Слот інвентарю всередині відкритого меню, або -1. */
    private static int inMenu(ScreenHandler handler, Predicate<ItemStack> wanted) {
        for (int i = handler.slots.size() - 36; i < handler.slots.size(); i++) {
            ItemStack stack = handler.getSlot(i).getStack();
            if (!stack.isEmpty() && wanted.test(stack)) return i;
        }
        return -1;
    }

    /** Кладе рівно один предмет у слот стійки. */
    private boolean insert(MinecraftClient client, ScreenHandler handler, int target, Item wanted) {
        int source = inMenu(handler, s -> s.isOf(wanted));
        if (source < 0) {
            if (!gathered) {
                startGather(client, List.of(new Need(s -> s.isOf(wanted), 1)));
            } else {
                finish(client, "Немає інгредієнта: " + Registries.ITEM.getId(wanted).getPath());
            }
            return false;
        }
        var self = client.player;
        client.interactionManager.clickSlot(handler.syncId, source, 0, SlotActionType.PICKUP, self);
        client.interactionManager.clickSlot(handler.syncId, target, 1, SlotActionType.PICKUP, self);
        client.interactionManager.clickSlot(handler.syncId, source, 0, SlotActionType.PICKUP, self);
        gathered = false;
        timer = 0;
        wait = 10;
        return true;
    }

    /** Набирає воду в порожні пляшки з джерела поруч. */
    private boolean fillBottle(MinecraftClient client) {
        ClientPlayerEntity self = client.player;
        int filled = 0;
        for (int i = 0; i < 36; i++) {
            if (water(self.getInventory().getStack(i))) filled++;
        }
        int glass = Gear.count(self, Items.GLASS_BOTTLE);
        if (filled >= 3 || glass < 0) return false;
        for (BlockPos pos : BlockPos.iterateOutwards(self.getBlockPos(), 3, 2, 3)) {
            if (client.world.getFluidState(pos).isOf(Fluids.WATER) && client.world.getBlockState(pos.up()).isAir()
                    && self.getEyePos().squaredDistanceTo(Vec3d.ofCenter(pos)) <= 16) {
                if (Gear.hold(client, glass)) {
                    Gear.look(self, Vec3d.ofCenter(pos).add(0, 0.4, 0));
                    client.interactionManager.interactItem(self, Hand.MAIN_HAND);
                }
                wait = 8;
                return true;
            }
        }
        return false;
    }

    private void brew(MinecraftClient client) {
        ClientPlayerEntity self = client.player;
        ScreenHandler handler = self.currentScreenHandler;
        if (!(handler instanceof BrewingStandScreenHandler stand)) {
            if (!gathered && block == null) {
                // скільки кожного інгредієнта треба (порошок ифрита ще й паливо)
                java.util.Map<Item, Integer> count = new java.util.LinkedHashMap<>();
                count.merge(Items.BLAZE_POWDER, 1, Integer::sum);
                for (Brews.Step part : chain) count.merge(part.ingredient(), 1, Integer::sum);
                if (form > 0) count.merge(Items.GUNPOWDER, 1, Integer::sum);
                if (form > 1) count.merge(Items.DRAGON_BREATH, 1, Integer::sum);
                List<Need> wanted = new ArrayList<>();
                wanted.add(new Need(stack -> water(stack) || stack.isOf(Items.GLASS_BOTTLE), 3));
                count.forEach((item, amount) -> wanted.add(new Need(stack -> stack.isOf(item), amount)));
                if (!missing(self, wanted).isEmpty()) {
                    startGather(client, wanted);
                    return;
                }
            }
            if (timer < 100 && fillBottle(client)) return;
            if (block == null || !client.world.getBlockState(block).isOf(Blocks.BREWING_STAND)) {
                block = find(client, pos -> client.world.getBlockState(pos).isOf(Blocks.BREWING_STAND));
                timer = 0;
                if (block == null) finish(client, "Поруч немає варильної стійки");
            } else if (timer > 600) {
                finish(client, "Не можу дійти до стійки");
            } else if (approach(client)) {
                open(client);
                wait = 20;
            }
            return;
        }
        if (timer > 1200) {
            finish(client, "Варіння не просувається");
            return;
        }
        if (stand.getFuel() == 0 && !handler.getSlot(4).hasStack()) {
            insert(client, handler, 4, Items.BLAZE_POWDER);
            return;
        }
        if (handler.getSlot(3).hasStack()) {
            wait = 20;
            return;
        }
        int bottles = 0;
        ItemStack first = ItemStack.EMPTY;
        for (int i = 0; i < 3; i++) {
            if (handler.getSlot(i).hasStack()) {
                bottles++;
                first = handler.getSlot(i).getStack();
            }
        }
        if (bottles < 3 && (bottles == 0 || water(first))) {
            int source = inMenu(handler, Chores::water);
            if (source >= 0) {
                client.interactionManager.clickSlot(handler.syncId, source, 0, SlotActionType.QUICK_MOVE, self);
                wait = 4;
                return;
            }
        }
        if (bottles == 0) {
            finish(client, "Немає пляшок з водою");
            return;
        }
        for (Brews.Step part : chain) {
            if (isPotion(first, part.from())) {
                insert(client, handler, 3, part.ingredient());
                return;
            }
        }
        if (!isPotion(first, potion)) {
            finish(client, "У стійці чуже зілля");
        } else if (form > 0 && first.isOf(Items.POTION)) {
            insert(client, handler, 3, Items.GUNPOWDER);
        } else if (form > 1 && first.isOf(Items.SPLASH_POTION)) {
            insert(client, handler, 3, Items.DRAGON_BREATH);
        } else {
            for (int i = 0; i < 3; i++) {
                client.interactionManager.clickSlot(handler.syncId, i, 0, SlotActionType.QUICK_MOVE, self);
            }
            finish(client, "Зілля готове");
        }
    }
}
