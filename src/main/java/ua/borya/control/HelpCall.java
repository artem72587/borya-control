package ua.borya.control;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.entity.player.PlayerEntity;

import java.util.ArrayDeque;
import java.util.Deque;

/** Напав гравець і справа погана: бот пише тімейтам в особисті, де він. */
public final class HelpCall implements ClientModInitializer {
    private final Deque<String> queue = new ArrayDeque<>();
    private String message = "";
    private long readyAt;
    private long sendAt;
    private long tick;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(MinecraftClient client) {
        tick++;
        ClientPlayerEntity self = client.player;
        Config config = BoryaControlClient.config;
        if (self == null || client.getNetworkHandler() == null || config.mode != Config.Mode.BOT) {
            queue.clear();
            return;
        }
        // по одному повідомленню на секунду, щоб сервер не вважав це спамом
        if (!queue.isEmpty() && tick >= sendAt) {
            sendAt = tick + 20;
            self.networkHandler.sendChatCommand("msg " + queue.poll() + " " + message);
        }
        var source = self.getRecentDamageSource();
        if (tick < readyAt || source == null || !(source.getAttacker() instanceof PlayerEntity enemy)
                || enemy == self) return;
        String attacker = enemy.getGameProfile().name();
        // проти важкої броні (алмази, незерит) кличемо одразу, інакше коли HP падає
        if (config.isTeammate(attacker) || enemy.getArmor() < 20 && self.getHealth() > 12) return;
        for (PlayerListEntry entry : client.getNetworkHandler().getPlayerList()) {
            String name = entry.getProfile().name();
            if (queue.size() < 3 && config.isTeammate(name) && name.matches("[A-Za-z0-9_]{1,16}")
                    && !name.equalsIgnoreCase(client.getSession().getUsername())) queue.add(name);
        }
        if (queue.isEmpty()) return;
        message = "Допоможи! На мене напав " + attacker + ", я на " + self.getBlockX() + " "
                + self.getBlockY() + " " + self.getBlockZ();
        readyAt = tick + 600;
    }
}
