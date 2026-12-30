package ua.borya.control;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.text.Text;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Записує меню та відповіді сервера після /market, /ah і /pay у config/borya_market.txt,
 * щоб знати, як на сервері виглядають ціни та підтвердження.
 */
final class MarketLog {
    private static long until;
    private static String last = "";

    private MarketLog() {
    }

    static void register() {
        ClientSendMessageEvents.COMMAND.register(command -> {
            if (!command.matches("(?i)(market|ah|pay|balance|bal|money)( .*)?")) return;
            until = System.currentTimeMillis() + 120_000;
            last = "";
            write("\n=== /" + command + "\n");
        });
        ClientReceiveMessageEvents.GAME.register((text, overlay) -> {
            if (!overlay && System.currentTimeMillis() < until) write("чат: " + text.getString() + "\n");
        });
        ClientTickEvents.END_CLIENT_TICK.register(MarketLog::tick);
    }

    private static void tick(MinecraftClient client) {
        if (System.currentTimeMillis() > until || client.player == null) return;
        ScreenHandler handler = client.player.currentScreenHandler;
        if (handler == client.player.playerScreenHandler) return;
        StringBuilder out = new StringBuilder("--- меню: ")
                .append(client.currentScreen == null ? "" : client.currentScreen.getTitle().getString()).append('\n');
        boolean any = false;
        for (int i = 0; i < handler.slots.size() - 36; i++) {
            ItemStack stack = handler.getSlot(i).getStack();
            if (stack.isEmpty()) continue;
            any = true;
            out.append(i).append(": ").append(stack.getName().getString()).append(" x").append(stack.getCount());
            var lore = stack.get(DataComponentTypes.LORE);
            if (lore != null) {
                for (Text line : lore.lines()) out.append(" | ").append(line.getString());
            }
            out.append('\n');
        }
        String menu = out.toString();
        if (any && !menu.equals(last)) {
            last = menu;
            write(menu);
        }
    }

    private static void write(String text) {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("borya_market.txt");
        try {
            // файл не росте без кінця
            if (Files.exists(file) && Files.size(file) > 300_000) Files.delete(file);
            Files.writeString(file, text, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            System.err.println("[borya] не вдалося записати ринок: " + e);
        }
    }
}
