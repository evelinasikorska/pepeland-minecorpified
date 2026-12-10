package local.pepelandchat.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import local.pepelandchat.ChatClient;
import local.pepelandchat.InputRouter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChatScreen.class)
abstract class ChatScreenMixin {
    @Shadow protected EditBox input;

    @Inject(method = "init", at = @At("RETURN"))
    private void minecorpified$highlightMentions(CallbackInfo callback) {
        input.addFormatter((slice, offset) -> ChatClient.formatMentionInput(input.getValue(), slice, offset));
    }

    @WrapMethod(method = "handleChatInput")
    private void pepelandChat$routeGlobalAlias(String input, boolean addToHistory, Operation<Void> original) {
        if (!ChatClient.aliasEnabled() || input.indexOf('!') < 0) {
            original.call(input, addToHistory);
            return;
        }
        var minecraft = Minecraft.getInstance();
        var connection = minecraft.getConnection();
        if (connection == null || minecraft.player == null) {
            original.call(input, addToHistory);
            return;
        }
        var screen = (ChatScreen) (Object) this;
        String normalized = screen.normalizeChatMessage(input);
        var route = InputRouter.route(normalized, true);
        if (route.action() == InputRouter.Action.PASS) {
            original.call(input, addToHistory);
            return;
        }

        var chat = minecraft.gui.hud.getChat();
        if (route.action() == InputRouter.Action.EMPTY) {
            chat.addClientSystemMessage(Component.translatable("pepeland_chat_customizer.alias.empty"));
            return;
        }
        if (addToHistory) {
            chat.addRecentChat(normalized);
        }
        switch (route.action()) {
            // Let a chat tab route escaped text to its active channel, including private chats.
            case CHAT -> original.call(route.payload(), false);
            case COMMAND -> connection.sendCommand(route.payload());
            default -> throw new IllegalStateException("Unexpected chat route");
        }
    }
}
