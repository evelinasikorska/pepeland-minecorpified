package local.pepelandchat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import local.pepelandchat.ChatClient;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.CommonListenerCookie;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ClientPacketListener.class)
abstract class ChatRestoreMixin {
    @WrapOperation(method = "<init>", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/components/ChatComponent;restoreState(Lnet/minecraft/client/gui/components/ChatComponent$State;)V"))
    private void pepelandChat$formatRestoredHistory(ChatComponent chat, ChatComponent.State state,
                                                    Operation<Void> restore,
                                                    @Local(argsOnly = true) CommonListenerCookie cookie) {
        var server = cookie.serverData();
        ChatClient.withChatRestoreScope(server == null ? null : server.ip, () -> restore.call(chat, state));
    }
}
