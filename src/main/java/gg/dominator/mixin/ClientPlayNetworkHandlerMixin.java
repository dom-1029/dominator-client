package gg.dominator.mixin;

import gg.dominator.Scan;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.EntitySpawnS2CPacket;
import net.minecraft.network.packet.s2c.play.ParticleS2CPacket;
import net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPlayNetworkHandler.class)
public class ClientPlayNetworkHandlerMixin {

    @Inject(method = "onEntitySpawn", at = @At("HEAD"))
    private void dominator$onEntitySpawn(EntitySpawnS2CPacket packet, CallbackInfo ci) {
        Scan.onPacketReceive(packet);
    }

    @Inject(method = "onParticle", at = @At("HEAD"))
    private void dominator$onParticle(ParticleS2CPacket packet, CallbackInfo ci) {
        Scan.onPacketReceive(packet);
    }

    @Inject(method = "onPlaySound", at = @At("HEAD"))
    private void dominator$onPlaySound(PlaySoundS2CPacket packet, CallbackInfo ci) {
        Scan.onPacketReceive(packet);
    }
}
