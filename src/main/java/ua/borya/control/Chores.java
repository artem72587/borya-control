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
import net.minecraft.block.Blocks;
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
    enum Kind { COLLECT, FISH, SELL, LOOT, CRAFT, MACRO, STORE, BREW, GATHER }

    /** Що треба знайти по скринях. */
    private record Need(Predicate<ItemStack> test, int count) {}

    private final Set<BlockPos> searched = new HashSet<>();
    private List<Need> needs = List.of();
    private Kind back;
    private boolean gathered;
    private RegistryEntry<Potion> potion;
    private Item effect;
    private boolean splash;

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

    private BlockPos chest(MinecraftClient client) {
        return find(client, pos -> {
            BlockEntity entity = client.world.getBlockEntity(pos);
            return (entity instanceof ChestBlockEntity || entity instanceof BarrelBlockEntity
                    || entity instanceof ShulkerBoxBlockEntity) && !searched.contains(pos);
        });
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
            leave(client);
            return;
        }
        if (!rest.isEmpty() && block == null) {
            block = chest(client);
            timer = 0;
            attempts = 0;
        }
        if (rest.isEmpty() || block == null) {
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

    /** Те, що бот лишає собі. */
    private static boolean keep(ItemStack stack) {
        return stack.get(DataComponentTypes.FOOD) != null || stack.isIn(ItemTags.SWORDS) || stack.isIn(ItemTags.AXES)
                || stack.isIn(ItemTags.PICKAXES) || stack.isIn(ItemTags.SHOVELS) || stack.isIn(ItemTags.HOES)
                || stack.getItem() instanceof ArrowItem || stack.isOf(Items.BOW) || stack.isOf(Items.CROSSBOW)
                || stack.isOf(Items.SHIELD) || stack.isOf(Items.TOTEM_OF_UNDYING) || stack.isOf(Items.FISHING_ROD)
                || stack.isOf(Items.POTION) || stack.isOf(Items.SPLASH_POTION);
    }

    private static boolean hasLoot(ClientPlayerEntity self) {
        for (int i = 0; i < 36; i++) {
            ItemStack stack = self.getInventory().getStack(i);
            if (!stack.isEmpty() && !keep(stack)) return true;
        }
        return false;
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
                if (!stack.isEmpty() && !keep(stack)) {
                    client.interactionManager.clickSlot(handler.syncId, slot, 0, SlotActionType.QUICK_MOVE, self);
                    wait = 4;
                    return;
                }
            }
            leave(client);
            return;
        }
        if (!hasLoot(self)) {
            finish(client, "Склав лут у скрині");
            return;
        }
        if (block == null) {
            block = chest(client);
            timer = 0;
            attempts = 0;
            if (block == null) {
                finish(client, "Поруч немає скрині з місцем");
                return;
            }
        }
        visit(client);
    }

    /** @return false, якщо такого зілля бот не вміє */
    boolean wantPotion(String name, boolean throwable) {
        switch (name) {
            case "healing" -> { potion = Potions.HEALING; effect = Items.GLISTERING_MELON_SLICE; }
            case "strength" -> { potion = Potions.STRENGTH; effect = Items.BLAZE_POWDER; }
            case "speed" -> { potion = Potions.SWIFTNESS; effect = Items.SUGAR; }
            case "fire" -> { potion = Potions.FIRE_RESISTANCE; effect = Items.MAGMA_CREAM; }
            case "regen" -> { potion = Potions.REGENERATION; effect = Items.GHAST_TEAR; }
            default -> { return false; }
        }
        splash = throwable;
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
                List<Need> wanted = new ArrayList<>(List.of(
                        new Need(s -> water(s) || s.isOf(Items.GLASS_BOTTLE), 3),
                        new Need(s -> s.isOf(Items.NETHER_WART), 1),
                        new Need(s -> s.isOf(Items.BLAZE_POWDER), effect == Items.BLAZE_POWDER ? 2 : 1),
                        new Need(s -> s.isOf(effect), 1)));
                if (splash) wanted.add(new Need(s -> s.isOf(Items.GUNPOWDER), 1));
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
        } else if (water(first)) {
            insert(client, handler, 3, Items.NETHER_WART);
        } else if (isPotion(first, Potions.AWKWARD)) {
            insert(client, handler, 3, effect);
        } else if (!isPotion(first, potion)) {
            finish(client, "У стійці чуже зілля");
        } else if (splash && first.isOf(Items.POTION)) {
            insert(client, handler, 3, Items.GUNPOWDER);
        } else {
            for (int i = 0; i < 3; i++) {
                client.interactionManager.clickSlot(handler.syncId, i, 0, SlotActionType.QUICK_MOVE, self);
            }
            finish(client, "Зілля готове");
        }
    }
}
