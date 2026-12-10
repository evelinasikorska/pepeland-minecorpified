package local.pepelandchat.mixin;

import local.pepelandchat.ChatClient;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundStartConfigurationPacket;
import net.minecraft.network.protocol.game.ClientboundTabListPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class TabWorldMixin {
    @Inject(method = "handleTabListCustomisation", at = @At("RETURN"))
    private void pepelandChat$readWorld(ClientboundTabListPacket packet, CallbackInfo callback) {
        ChatClient.updateTab(packet.header(), packet.footer());
    }

    @Inject(method = "handleRespawn", at = @At("RETURN"))
    private void pepelandChat$clearWorldOnRespawn(ClientboundRespawnPacket packet, CallbackInfo callback) {
        ChatClient.clearTab();
    }

    @Inject(method = "handleConfigurationStart", at = @At("RETURN"))
    private void pepelandChat$clearWorldOnTransfer(ClientboundStartConfigurationPacket packet, CallbackInfo callback) {
        ChatClient.clearTab();
    }
}
