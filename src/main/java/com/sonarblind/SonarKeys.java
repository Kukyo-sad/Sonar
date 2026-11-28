package com.sonarblind;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

public final class SonarKeys {
    public static KeyMapping BIG;
    public static KeyMapping SMALL;
    public static KeyMapping TOGGLE;
    public static KeyMapping CLEAR;
    public static KeyMapping HUD;

    private SonarKeys() {
    }

    public static void register() {
        KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("sonarblind", "main"));
        BIG = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.sonarblind.big", InputConstants.Type.KEYSYM, InputConstants.KEY_V, cat));
        SMALL = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.sonarblind.small", InputConstants.Type.KEYSYM, InputConstants.KEY_B, cat));
        TOGGLE = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.sonarblind.toggle", InputConstants.Type.KEYSYM, InputConstants.KEY_Z, cat));
        CLEAR = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.sonarblind.clear", InputConstants.Type.KEYSYM, InputConstants.KEY_X, cat));
        HUD = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.sonarblind.hud", InputConstants.Type.KEYSYM, InputConstants.KEY_H, cat));
    }
}
