package ua.borya.control.army;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

/** Клавіші: O — меню 10 Борь, V — взяти наступного, B — повернутися в себе. */
public final class ArmyClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        KeyBinding menu = key("army", GLFW.GLFW_KEY_O);
        KeyBinding next = key("next", GLFW.GLFW_KEY_V);
        KeyBinding back = key("back", GLFW.GLFW_KEY_B);
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (menu.wasPressed()) {
                if (client.currentScreen == null) client.setScreen(new ArmyScreen());
            }
            while (next.wasPressed()) send(client, "borya next");
            while (back.wasPressed()) send(client, "borya back");
        });
    }

    private static KeyBinding key(String id, int code) {
        return KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.borya_control." + id, InputUtil.Type.KEYSYM, code, "category.borya_control"));
    }

    static void send(MinecraftClient client, String command) {
        if (client.player != null) client.player.networkHandler.sendChatCommand(command);
    }
}
