package com.claudehands;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

public class ClaudeHands implements ClientModInitializer {
    static KeyMapping OPEN, STOP;

    /** One place to change if Mojang renames setScreen again. */
    static void show(Screen s) { Minecraft.getInstance().setScreenAndShow(s); }

    @Override
    public void onInitializeClient() {
        Cfg.load();
        Actions.init();
        KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("claudehands", "main"));
        OPEN = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.claudehands.open", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, cat));
        STOP = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.claudehands.stop", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_J, cat));
        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            while (OPEN.consumeClick()) show(new MainScreen(null));
            while (STOP.consumeClick()) Tasks.stopAll("hotkey");
            Tasks.tick();
        });
    }
}
