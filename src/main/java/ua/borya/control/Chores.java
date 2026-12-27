package ua.borya.control;

import net.minecraft.block.entity.BlockEntity;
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
    enum Kind { COLLECT, FISH, SELL, LOOT, CRAFT, MACRO }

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
        if (client.player.getEyePos().squaredDistanceTo(Vec3d.ofCenter(block)) <= 16) {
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
                    || !client.world.getFluidState(pos).isEmpty()
                    || Vec3d.ofBottomCenter(pos).add(0, 1.6, 0).squaredDistanceTo(Vec3d.ofCenter(target)) > 14) continue;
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
}
