package ua.borya.control;

import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/** CONTROLLER: запис дій (тіні-задачі) та копіювання наброска. */
final class Recorder {
    static boolean recording;
    static BlockPos corner1, corner2;

    private static BlockPos useBlock, placeAt;
    private static String useStep, placeId;
    private static int useTicks;
    private static final Map<BlockPos, String> breaking = new LinkedHashMap<>();
    private static Map<String, Integer> before;

    private Recorder() {}

    private static boolean active(Object player) {
        return recording && BoryaControlClient.config.mode == Config.Mode.CONTROLLER
                && player == MinecraftClient.getInstance().player;
    }

    private static String xyz(BlockPos pos) {
        return pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }

    private static void add(String step) {
        BoryaControlClient.config.macro.add(step);
        BoryaControlClient.save();
        var player = MinecraftClient.getInstance().player;
        if (player != null) player.sendMessage(Text.literal("Записано: " + step), true);
    }

    static void register() {
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (active(player) && useStep == null) {
                useBlock = hit.getBlockPos().toImmutable();
                placeAt = useBlock.offset(hit.getSide());
                useStep = "use " + xyz(useBlock) + " " + hit.getSide().name().toLowerCase() + " "
                        + xyz(player.getBlockPos());
                placeId = player.getStackInHand(hand).getItem() instanceof BlockItem item
                        && world.getBlockState(placeAt).isReplaceable()
                        ? Registries.BLOCK.getId(item.getBlock()).toString() : null;
                useTicks = 0;
            }
            return ActionResult.PASS;
        });
        AttackBlockCallback.EVENT.register((player, world, hand, pos, direction) -> {
            if (active(player)) breaking.put(pos.toImmutable(), "break " + xyz(pos) + " " + xyz(player.getBlockPos()));
            return ActionResult.PASS;
        });
        ClientSendMessageEvents.COMMAND.register(command -> {
            if (recording && !command.matches("(?i)(l|log|login|reg|register|msg|tpaccept)( .*)?")) {
                add("cmd " + command);
            }
        });
    }

    static void toggle() {
        recording = !recording;
        useStep = null;
        breaking.clear();
        before = null;
        var player = MinecraftClient.getInstance().player;
        if (player == null) return;
        if (!recording) add("goto " + xyz(player.getBlockPos()));
        player.sendMessage(Text.literal(recording ? "Запис увімкнено (K - зупинити)" : "Запис зупинено"), false);
    }

    private static Map<String, Integer> inventory(ClientPlayerEntity player) {
        Map<String, Integer> result = new TreeMap<>();
        for (int i = 0; i < 36; i++) {
            ItemStack stack = player.getInventory().getStack(i);
            if (!stack.isEmpty()) result.merge(Registries.ITEM.getId(stack.getItem()).toString(), stack.getCount(), Integer::sum);
        }
        return result;
    }

    static void tick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (!recording || player == null || client.world == null) return;
        boolean open = player.currentScreenHandler != player.playerScreenHandler;
        if (useStep != null) {
            if (open) {
                add(useStep);
                useStep = null;
            } else if (++useTicks > 8) {
                // меню не відкрилось: або поставили блок, або натиснули кнопку
                boolean placed = placeId != null && Registries.BLOCK.getId(client.world.getBlockState(placeAt).getBlock())
                        .toString().equals(placeId);
                add(placed ? "place " + xyz(placeAt) + " " + placeId : useStep);
                useStep = null;
            }
        }
        for (var iterator = breaking.entrySet().iterator(); iterator.hasNext(); ) {
            var entry = iterator.next();
            if (client.world.getBlockState(entry.getKey()).isAir()) {
                add(entry.getValue());
                iterator.remove();
            }
        }
        if (open && before == null) {
            before = inventory(player);
        } else if (!open && before != null) {
            Map<String, Integer> after = inventory(player);
            Map<String, Integer> all = new TreeMap<>(before);
            after.keySet().forEach(k -> all.putIfAbsent(k, 0));
            for (String item : all.keySet()) {
                int difference = after.getOrDefault(item, 0) - before.getOrDefault(item, 0);
                if (difference < 0) add("put " + item + " " + -difference);
            }
            for (String item : all.keySet()) {
                int difference = after.getOrDefault(item, 0) - before.getOrDefault(item, 0);
                if (difference > 0) add("take " + item + " " + difference);
            }
            add("close");
            before = null;
        }
    }

    private static BlockHitResult looking() {
        var player = MinecraftClient.getInstance().player;
        if (player == null) return null;
        HitResult hit = player.raycast(32, 1.0f, false);
        return hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK ? block : null;
    }

    /** J: по черзі ставить перший і другий кут наброска. */
    static void corner() {
        BlockHitResult hit = looking();
        var player = MinecraftClient.getInstance().player;
        if (hit == null || player == null) return;
        if (corner1 == null || corner2 != null) {
            corner1 = hit.getBlockPos();
            corner2 = null;
            player.sendMessage(Text.literal("Кут 1: " + xyz(corner1)), false);
        } else {
            corner2 = hit.getBlockPos();
            player.sendMessage(Text.literal("Кут 2: " + xyz(corner2) + ". Тепер «Зберегти» в меню наброска"), false);
        }
    }

    /** Кут із меню: блок під прицілом, а якщо дивимось у небо - під ногами. */
    static void setCorner(int number) {
        var player = MinecraftClient.getInstance().player;
        if (player == null) return;
        BlockHitResult hit = looking();
        BlockPos pos = hit != null ? hit.getBlockPos() : player.getBlockPos().down();
        if (number == 1) corner1 = pos;
        else corner2 = pos;
        BoryaControlClient.lastMessage = "Кут " + number + ": " + xyz(pos);
    }

    static String saveBlueprint() {
        var world = MinecraftClient.getInstance().world;
        if (corner1 == null || corner2 == null || world == null) return "Спершу поставте два кути клавішею J";
        BlockPos min = BlockPos.min(corner1, corner2);
        BlockPos max = BlockPos.max(corner1, corner2);
        long volume = (long) (max.getX() - min.getX() + 1) * (max.getY() - min.getY() + 1) * (max.getZ() - min.getZ() + 1);
        if (volume > 20_000) return "Ділянка завелика";
        var list = new java.util.ArrayList<String>();
        for (int y = min.getY(); y <= max.getY(); y++) {
            for (int x = min.getX(); x <= max.getX(); x++) {
                for (int z = min.getZ(); z <= max.getZ(); z++) {
                    var state = world.getBlockState(new BlockPos(x, y, z));
                    if (state.isAir() || !state.getFluidState().isEmpty()) continue;
                    list.add((x - min.getX()) + " " + (y - min.getY()) + " " + (z - min.getZ()) + " "
                            + Registries.BLOCK.getId(state.getBlock()));
                }
            }
        }
        if (list.size() > 3000) return "Забагато блоків (" + list.size() + "), максимум 3000";
        BoryaControlClient.config.blueprint = list;
        BoryaControlClient.save();
        return "Збережено блоків: " + list.size();
    }

    /** Ділить набросок між ботами і ставить його там, куди дивиться гравець. */
    static String build() {
        BlockHitResult hit = looking();
        var blueprint = BoryaControlClient.config.blueprint;
        if (blueprint.isEmpty()) return "Набросок порожній";
        if (hit == null) return "Подивіться на блок, де починати";
        BlockPos origin = hit.getBlockPos().offset(hit.getSide());
        BoryaControlClient.dropStale();
        var names = BoryaControlClient.bots.keySet().stream()
                .filter(n -> BoryaControlClient.selected.isEmpty() || BoryaControlClient.selected.contains(n)).toList();
        if (names.isEmpty()) return "Немає ботів";
        for (int bot = 0; bot < names.size(); bot++) {
            var steps = new StringBuilder("once");
            for (int i = bot; i < blueprint.size(); i += names.size()) {
                String[] p = blueprint.get(i).split(" ");
                BlockPos at = origin.add(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
                steps.append('\n').append("place ").append(xyz(at)).append(' ').append(p[3]);
            }
            BoryaControlClient.sendTo(names.get(bot), "macro", steps.toString());
        }
        return "Будують ботів: " + names.size() + ", блоків: " + blueprint.size();
    }
}
