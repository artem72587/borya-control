package ua.borya.control.army;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.structure.StructurePlacementData;
import net.minecraft.structure.StructureTemplate;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static net.minecraft.server.command.CommandManager.argument;
import static net.minecraft.server.command.CommandManager.literal;

/** Серверна частина: команда /borya. Ботів створює мод Carpet. */
public final class Army implements ModInitializer {
    static final int SIZE = 10;

    static final Map<String, Bot> BOTS = new LinkedHashMap<>();
    static final Set<String> TEAM = new HashSet<>();
    /** хто керує -> номер Борі, з яким він зараз помінявся місцями */
    private static final Map<UUID, Integer> CONTROL = new HashMap<>();

    static String name(int index) {
        return "Borya" + index;
    }

    static boolean isBot(String name) {
        for (int i = 1; i <= SIZE; i++) {
            if (name(i).equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    @Override
    public void onInitialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> {
            var root = literal("borya").requires(source -> source.hasPermissionLevel(2));
            root.then(literal("spawn").executes(c -> spawn(c)));
            root.then(literal("remove").executes(c -> remove(c)));
            root.then(literal("next").executes(c -> next(c)));
            root.then(literal("back").executes(c -> back(c)));
            root.then(literal("control").then(argument("n", IntegerArgumentType.integer(1, SIZE))
                    .executes(c -> control(c, IntegerArgumentType.getInteger(c, "n")))));
            root.then(literal("team").then(argument("name", StringArgumentType.word()).executes(c -> {
                String who = StringArgumentType.getString(c, "name").toLowerCase();
                boolean added = !TEAM.remove(who) && TEAM.add(who);
                return say(c, who + (added ? " тепер тімейт" : " більше не тімейт"));
            })));
            // /borya do <0 = всі | 1..10> <дія> [аргумент]
            root.then(literal("do").then(argument("n", IntegerArgumentType.integer(0, SIZE))
                    .then(argument("action", StringArgumentType.word())
                            .executes(c -> order(c, ""))
                            .then(argument("arg", StringArgumentType.greedyString())
                                    .executes(c -> order(c, StringArgumentType.getString(c, "arg")))))));
            dispatcher.register(root);
        });

        ServerTickEvents.START_SERVER_TICK.register(server -> BOTS.forEach((name, bot) -> {
            ServerPlayerEntity player = server.getPlayerManager().getPlayer(name);
            if (player != null && player.isAlive()) bot.tick(server, player);
        }));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> restore(server, handler.player));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) restore(server, player);
            BOTS.clear();
            CONTROL.clear();
        });
    }

    private static int say(CommandContext<ServerCommandSource> context, String text) {
        context.getSource().sendFeedback(() -> Text.literal(text), false);
        return 1;
    }

    private static int spawn(CommandContext<ServerCommandSource> context) throws CommandSyntaxException {
        if (!FabricLoader.getInstance().isModLoaded("carpet")) {
            return say(context, "Потрібен мод Carpet на сервері");
        }
        ServerPlayerEntity player = context.getSource().getPlayerOrThrow();
        MinecraftServer server = context.getSource().getServer();
        for (int i = 1; i <= SIZE; i++) {
            BOTS.computeIfAbsent(name(i), n -> new Bot(BOTS.size()));
            if (server.getPlayerManager().getPlayer(name(i)) == null) {
                server.getCommandManager().executeWithPrefix(player.getCommandSource(),
                        "player " + name(i) + " spawn");
            }
        }
        return say(context, "Створюю " + SIZE + " Борь");
    }

    private static int remove(CommandContext<ServerCommandSource> context) throws CommandSyntaxException {
        MinecraftServer server = context.getSource().getServer();
        ServerPlayerEntity player = context.getSource().getPlayerOrThrow();
        for (ServerPlayerEntity other : server.getPlayerManager().getPlayerList()) restore(server, other);
        for (int i = 1; i <= SIZE; i++) {
            if (server.getPlayerManager().getPlayer(name(i)) != null) {
                server.getCommandManager().executeWithPrefix(player.getCommandSource(),
                        "player " + name(i) + " kill");
            }
        }
        BOTS.clear();
        return say(context, "Борі прибрані");
    }

    private static int order(CommandContext<ServerCommandSource> context, String arg) throws CommandSyntaxException {
        ServerPlayerEntity owner = context.getSource().getPlayerOrThrow();
        int number = IntegerArgumentType.getInteger(context, "n");
        String action = StringArgumentType.getString(context, "action");
        MinecraftServer server = context.getSource().getServer();
        int count = 0;
        for (int i = 1; i <= SIZE; i++) {
            if (number != 0 && number != i) continue;
            ServerPlayerEntity player = server.getPlayerManager().getPlayer(name(i));
            if (player == null) continue;
            Bot bot = BOTS.computeIfAbsent(name(i), n -> new Bot(BOTS.size()));
            if (action.equals("come")) {
                bot.stop();
                player.teleport(owner.getServerWorld(), owner.getX(), owner.getY(), owner.getZ(),
                        owner.getYaw(), owner.getPitch());
            } else if (action.equals("build")) {
                return build(context, player, arg);
            } else {
                String error = bot.order(action, arg.strip(), owner, player);
                if (!error.isEmpty()) return say(context, error);
            }
            count++;
        }
        return say(context, count == 0 ? "Немає таких Борь, натисніть «Створити»" : "Виконують: " + count);
    }

    /** Миттєво ставить структуру, збережену структурним блоком, біля Борі. */
    private static int build(CommandContext<ServerCommandSource> context, ServerPlayerEntity bot, String arg) {
        Identifier id = Identifier.tryParse(arg.strip());
        if (id == null) return say(context, "Невірна назва схеми");
        ServerWorld world = bot.getServerWorld();
        Optional<StructureTemplate> template = world.getServer().getStructureTemplateManager().getTemplate(id);
        if (template.isEmpty()) return say(context, "Схему не знайдено: " + arg);
        BlockPos pos = bot.getBlockPos().add(2, 0, 2);
        template.get().place(world, pos, pos, new StructurePlacementData(), world.getRandom(), 2);
        return say(context, "Збудовано: " + arg);
    }

    private static int control(CommandContext<ServerCommandSource> context, int number) throws CommandSyntaxException {
        ServerPlayerEntity player = context.getSource().getPlayerOrThrow();
        MinecraftServer server = context.getSource().getServer();
        restore(server, player);
        ServerPlayerEntity bot = server.getPlayerManager().getPlayer(name(number));
        if (bot == null) return say(context, name(number) + " немає на сервері");
        if (CONTROL.containsValue(number)) return say(context, name(number) + " уже зайнятий");
        swap(player, bot);
        bot.setInvulnerable(true);
        BOTS.computeIfAbsent(name(number), n -> new Bot(BOTS.size())).stop();
        CONTROL.put(player.getUuid(), number);
        return say(context, "Ви керуєте " + name(number));
    }

    private static int next(CommandContext<ServerCommandSource> context) throws CommandSyntaxException {
        ServerPlayerEntity player = context.getSource().getPlayerOrThrow();
        int current = CONTROL.getOrDefault(player.getUuid(), 0);
        for (int step = 1; step <= SIZE; step++) {
            int number = (current + step - 1) % SIZE + 1;
            if (context.getSource().getServer().getPlayerManager().getPlayer(name(number)) != null) {
                return control(context, number);
            }
        }
        return say(context, "Борь немає, натисніть «Створити»");
    }

    private static int back(CommandContext<ServerCommandSource> context) throws CommandSyntaxException {
        restore(context.getSource().getServer(), context.getSource().getPlayerOrThrow());
        return say(context, "Ви знову ви");
    }

    private static void restore(MinecraftServer server, ServerPlayerEntity player) {
        Integer number = CONTROL.get(player.getUuid());
        if (number == null) return;
        ServerPlayerEntity bot = server.getPlayerManager().getPlayer(name(number));
        if (bot == null) return; // речі лишаються в даних бота, доки він не повернеться
        swap(player, bot);
        bot.setInvulnerable(false);
        CONTROL.remove(player.getUuid());
    }

    /** Міняє місцями позиції, інвентарі, здоров'я та голод. */
    private static void swap(ServerPlayerEntity a, ServerPlayerEntity b) {
        PlayerInventory first = a.getInventory();
        PlayerInventory second = b.getInventory();
        for (int i = 0; i < first.size(); i++) {
            ItemStack stack = first.getStack(i).copy();
            first.setStack(i, second.getStack(i).copy());
            second.setStack(i, stack);
        }
        float health = a.getHealth();
        a.setHealth(b.getHealth());
        b.setHealth(health);
        int food = a.getHungerManager().getFoodLevel();
        a.getHungerManager().setFoodLevel(b.getHungerManager().getFoodLevel());
        b.getHungerManager().setFoodLevel(food);

        ServerWorld world = a.getServerWorld();
        double x = a.getX(), y = a.getY(), z = a.getZ();
        float yaw = a.getYaw(), pitch = a.getPitch();
        a.teleport(b.getServerWorld(), b.getX(), b.getY(), b.getZ(), b.getYaw(), b.getPitch());
        b.teleport(world, x, y, z, yaw, pitch);
    }
}
