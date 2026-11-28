package com.sonarblind;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Клиентский сонар для игры за слепого. Серверу ничего ставить не нужно. */
public class SonarBlindClient implements ClientModInitializer {
    public static final String MODID = "sonarblind";
    public static final Logger LOGGER = LoggerFactory.getLogger(MODID);

    @Override
    public void onInitializeClient() {
        SonarConfig.load();
        SonarKeys.register();
        ClientTickEvents.END_CLIENT_TICK.register(SonarClient::tick);
        HudElementRegistry.attachElementBefore(
                VanillaHudElements.CROSSHAIR,
                Identifier.fromNamespaceAndPath(MODID, "view"),
                SonarHud::extract);
    }
}
