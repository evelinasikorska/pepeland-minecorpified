package local.pepelandchat.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import local.pepelandchat.ChatClient;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(PlayerTabOverlay.class)
abstract class TabNameMixin {
    @WrapMethod(method = "getNameForDisplay")
    private Component minecorpified$decorateTabName(PlayerInfo player, Operation<Component> original) {
        // Figura can return a decorated row early from its own callback.
        return ChatClient.formatTabName(original.call(player), player);
    }
}
