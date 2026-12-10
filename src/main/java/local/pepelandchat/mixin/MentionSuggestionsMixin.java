package local.pepelandchat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.brigadier.suggestion.Suggestions;
import local.pepelandchat.ChatClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.concurrent.CompletableFuture;

@Mixin(CommandSuggestions.class)
abstract class MentionSuggestionsMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow @Final private Screen screen;
    @Shadow @Final private EditBox input;
    @Shadow private boolean messagesAllowed;
    @Shadow private CompletableFuture<Suggestions> pendingSuggestions;

    @Unique private CompletableFuture<Suggestions> minecorpified$mentionRequest;
    @Unique private String minecorpified$mentionDraft;
    @Unique private int minecorpified$mentionCursor;

    @WrapOperation(method = "keyPressed", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/components/CommandSuggestions;showSuggestions(Z)V"))
    private void minecorpified$completeMention(CommandSuggestions popup, boolean narrate, Operation<Void> original) {
        if (screen instanceof ChatScreen && messagesAllowed) {
            String text = input.getValue();
            int cursor = input.getCursorPosition();
            if (minecorpified$mentionRequest != null && minecorpified$mentionRequest == pendingSuggestions) {
                if (text.equals(minecorpified$mentionDraft) && cursor == minecorpified$mentionCursor) {
                    original.call(popup, narrate);
                    return;
                }
                pendingSuggestions = null;
            }
            var connection = minecraft.getConnection();
            var future = ChatClient.mentionSuggestions(text, cursor);
            if (future != null) {
                minecorpified$mentionRequest = future;
                minecorpified$mentionDraft = text;
                minecorpified$mentionCursor = cursor;
                pendingSuggestions = future;
                future.thenAccept(result -> minecraft.execute(() -> {
                    if (pendingSuggestions == future && minecraft.gui.screen() == screen && minecraft.getConnection() == connection
                        && input.getValue().equals(text) && input.getCursorPosition() == cursor) {
                        ChatClient.rememberSuggestedNames(result);
                        popup.showSuggestions(narrate);
                    }
                }));
                return;
            }
        }
        original.call(popup, narrate);
    }
}
