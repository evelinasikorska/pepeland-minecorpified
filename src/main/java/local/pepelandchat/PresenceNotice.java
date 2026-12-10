package local.pepelandchat;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

import java.util.Optional;
import java.util.regex.Pattern;

import static local.pepelandchat.ChatMessage.Kind;

record PresenceNotice(Kind kind, String username) {
    private static final Pattern ORDINARY = Pattern.compile(
        "^\\[([+-])]\\h*(?:\uFFFC\\h*)?([A-Za-z0-9_]{1,16})(?:\\h+[\\p{S}\\p{Co}\\p{M}\u200D]+)*\\h*$");
    private static final Pattern FRIEND = Pattern.compile(
        "^\\[Друзья]\\h+(?:\uFFFC\\h*)?([A-Za-z0-9_]{1,16})\\h+(заш[её]л на|вышел с)\\h+PepeLand\\.?$");

    static PresenceNotice parse(Component component) {
        var text = new StringBuilder();
        component.visit((style, part) -> {
            text.append(part);
            return Optional.empty();
        }, Style.EMPTY);

        var ordinary = ORDINARY.matcher(text);
        if (ordinary.matches()) {
            return new PresenceNotice(ordinary.group(1).equals("+") ? Kind.JOIN : Kind.QUIT, ordinary.group(2));
        }
        var friend = FRIEND.matcher(text);
        if (friend.matches()) {
            return new PresenceNotice(friend.group(2).startsWith("заш") ? Kind.FRIEND_JOIN : Kind.FRIEND_QUIT, friend.group(1));
        }
        return null;
    }

    boolean visible(ChatConfig config) {
        if (kind == Kind.JOIN && config.presenceExceptions.contains(ChatConfig.playerKey(username))) {
            return true;
        }
        return ChatFormatter.visible(kind, config);
    }
}
