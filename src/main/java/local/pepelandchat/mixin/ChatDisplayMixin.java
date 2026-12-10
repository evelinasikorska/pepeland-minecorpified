package local.pepelandchat.mixin;

import local.pepelandchat.ChatClient;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(ChatComponent.class)
abstract class ChatDisplayMixin {
    @ModifyArg(method = "addMessage", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/components/ChatComponent;addMessageToDisplayQueue(Lnet/minecraft/client/multiplayer/chat/GuiMessage;)V"),
        index = 0)
    private GuiMessage pepelandChat$rememberWorld(GuiMessage entry) {
        ChatClient.rememberWorld(entry);
        return entry;
    }
}
