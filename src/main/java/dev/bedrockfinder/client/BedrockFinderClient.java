package dev.bedrockfinder.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

/** Client-only entrypoint: registers the Right Shift keybind that opens the Bedrock Finder GUI. */
public final class BedrockFinderClient implements ClientModInitializer {
    public static final String MOD_ID = "bedrockfinder";
    private static KeyMapping openKey;

    @Override
    public void onInitializeClient() {
        KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));
        openKey = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.bedrockfinder.open", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, category));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            // consumeClick() only fires while no screen is open, which is what we want.
            while (openKey.consumeClick()) {
                if (mc.player != null && mc.level != null) mc.setScreenAndShow(new FinderScreen());
            }
        });
    }

    static void copy(String text) {
        Minecraft.getInstance().keyboardHandler.setClipboard(text);
    }
}
