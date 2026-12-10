package local.pepelandchat.mixin;

import local.pepelandchat.ChatClient;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.multiplayer.chat.GuiMessageSource;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(GuiMessage.class)
abstract class GuiMessageMixin {
    @ModifyArg(method = "splitLines", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/components/ComponentRenderUtils;wrapComponents(Lnet/minecraft/network/chat/FormattedText;ILnet/minecraft/client/gui/Font;)Ljava/util/List;"), index = 0)
    private FormattedText pepelandChat$formatDisplayedText(FormattedText text) {
        GuiMessage entry = (GuiMessage) (Object) this;
        if (entry.source() == GuiMessageSource.SYSTEM_SERVER && text instanceof Component component) {
            return ChatClient.formatServerChat(entry, component);
        }
        return text;
    }
}
