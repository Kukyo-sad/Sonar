package com.sonarblind.mixin;

import com.sonarblind.SonarClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Перехватывает звуки, которые сервер присылает клиенту. Ничего не отправляет на сервер. */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {

    @Inject(method = "handleSoundEvent", at = @At("HEAD"))
    private void sonarblind$onSound(ClientboundSoundPacket packet, CallbackInfo ci) {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (!mc.isSameThread()) {
                return;
            }
            String path = packet.getSound().value().location().getPath();
            SonarClient.onSound(packet.getX(), packet.getY(), packet.getZ(), path, packet.getVolume());
        } catch (Throwable ignored) {
        }
    }

    @Inject(method = "handleSoundEntityEvent", at = @At("HEAD"))
    private void sonarblind$onEntitySound(ClientboundSoundEntityPacket packet, CallbackInfo ci) {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (!mc.isSameThread() || mc.level == null) {
                return;
            }
            Entity e = mc.level.getEntity(packet.getId());
            if (e == null) {
                return;
            }
            String path = packet.getSound().value().location().getPath();
            SonarClient.onSound(e.getX(), e.getY(), e.getZ(), path, packet.getVolume());
        } catch (Throwable ignored) {
        }
    }
}
