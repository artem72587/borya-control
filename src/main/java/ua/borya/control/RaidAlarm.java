package ua.borya.control;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.MinecraftClient;

/** Слово «рейд» у чаті від своїх: бот кидає справи і йде на /clan home. */
public final class RaidAlarm implements ClientModInitializer {
    private long readyAt;

    @Override
    public void onInitializeClient() {
        ClientReceiveMessageEvents.GAME.register((text, overlay) -> {
            if (!overlay) hear(null, text.getString());
        });
        ClientReceiveMessageEvents.CHAT.register((text, signed, sender, params, time) ->
                hear(sender == null ? null : sender.name(), text.getString()));
    }

    private void hear(String sender, String text) {
        MinecraftClient client = MinecraftClient.getInstance();
        Config config = BoryaControlClient.config;
        if (config.mode != Config.Mode.BOT || !config.chatOrders || client.player == null
                || System.currentTimeMillis() < readyAt) return;
        String said = text;
        if (sender == null) {
            // чат сервера: «значок Нік » текст»
            int at = text.indexOf('»');
            if (at < 0) return;
            said = text.substring(at + 1);
            for (String word : text.substring(0, at).split("[^A-Za-z0-9_]+")) {
                if (trusted(config, word)) sender = word;
            }
        }
        if (sender == null || !trusted(config, sender)
                || sender.equalsIgnoreCase(client.getSession().getUsername())) return;
        if (!said.toLowerCase().matches("(?s).*(рейд|raid).*")) return;
        readyAt = System.currentTimeMillis() + 30_000;
        // перезапуск зв'язку зупиняє поточну задачу бота
        BoryaControlClient.restart();
        client.player.networkHandler.sendChatCommand("clan home");
    }

    private static boolean trusted(Config config, String name) {
        return !name.isEmpty() && (name.equalsIgnoreCase(config.owner) || config.isTeammate(name));
    }
}
