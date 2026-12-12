package local.pepelandchat;

import com.google.common.net.InternetDomainName;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.context.StringRange;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.multiplayer.chat.GuiMessageSource;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

public final class ChatClient implements ClientModInitializer {
    private static final PepelandParser PARSER = new PepelandParser();
    private static final ChatFormatter FORMATTER = new ChatFormatter();
    private static final boolean PPL_MINI_LOADED = FabricLoader.getInstance().isModLoaded("pplmini");
    private static final Map<GuiMessage, String> MESSAGE_WORLDS = new WeakHashMap<>();
    private static final ThreadLocal<Boolean> RESTORING_PEPELAND_CHAT = new ThreadLocal<>();
    private static final LinkedHashMap<String, ChatMessage.Name> OBSERVED_PLAYERS = new LinkedHashMap<>();
    private static String checkedAddress;
    private static boolean checkedPepeland;
    private static ChatConfig config = new ChatConfig();
    private static Component tabHeader;
    private static Component tabFooter;
    private static String currentWorld;

    @Override
    public void onInitializeClient() {
        config = ChatConfig.load(ChatConfig.path());
        ComponentCapture.register();
        ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) ->
            overlay || !onPepeland() || visibleServerMessage(message, config));
        ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> {
            clearTab();
            if (!listener.getConnection().isConnected()) {
                MESSAGE_WORLDS.clear();
                OBSERVED_PLAYERS.clear();
            }
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> {
            if (!onPepeland()) {
                return;
            }
            dispatcher.register(literal("pplchat").executes(command -> {
                var minecraft = Minecraft.getInstance();
                minecraft.schedule(() -> minecraft.gui.setScreen(settings(null)));
                return 1;
            }).then(ComponentCapture.command()));
        });
    }

    static boolean onPepeland() {
        var minecraft = Minecraft.getInstance();
        var server = minecraft.getCurrentServer();
        if (server == null || minecraft.getConnection() == null) {
            return false;
        }
        if (!Objects.equals(checkedAddress, server.ip)) {
            checkedAddress = server.ip;
            checkedPepeland = isPepelandAddress(server.ip);
        }
        return checkedPepeland;
    }

    static boolean isPepelandAddress(String address) {
        if (address == null || !ServerAddress.isValidAddress(address)) {
            return false;
        }
        String host = ServerAddress.parseString(address).getHost().toLowerCase(Locale.ROOT);
        if (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        return host.endsWith(".pepeland.net") && InternetDomainName.isValid(host);
    }

    public static boolean aliasEnabled() {
        return config.globalAlias && onPepeland();
    }

    public static Component formatServerChat(GuiMessage entry, Component original) {
        if (!config.formatChat || !formattingScope(ChatClient::onPepeland)) {
            return original;
        }
        try {
            String self = Minecraft.getInstance().getUser().getName();
            var parsed = PARSER.parse(original, self, config.inferWorldFromTab ? MESSAGE_WORLDS.get(entry) : null,
                PPL_MINI_LOADED);
            if (parsed == null) {
                return original;
            }
            if (parsed.message().kind() == ChatMessage.Kind.PLAYER) {
                var name = parsed.message().name();
                rememberPlayer(name.identity().username(), name);
            }
            return FORMATTER.formatPublicChat(parsed, config, ChatClient::mentionColors);
        } catch (RuntimeException error) {
            return original;
        }
    }

    public static CompletableFuture<Suggestions> mentionSuggestions(String text, int cursor) {
        var token = MentionText.tokenAt(text, cursor);
        if (token == null || !onPepeland()) {
            return null;
        }
        var connection = Minecraft.getInstance().getConnection();
        var local = connection.getOnlinePlayers().stream().map(player -> player.getProfile().name()).toList();
        Suggestions fallback = mentionResults(token, local, List.of());
        var dispatcher = connection.getCommands();
        if (token.prefix().isEmpty() || dispatcher.getRoot().getChild("find") == null) {
            return CompletableFuture.completedFuture(fallback);
        }
        try {
            var input = new StringReader("/find " + token.prefix());
            input.skip();
            var parsed = dispatcher.parse(input, connection.getSuggestionsProvider());
            return dispatcher.getCompletionSuggestions(parsed, input.getTotalLength())
                .handle((remote, failure) -> failure == null && remote != null
                    ? mentionResults(token, local, remote.getList().stream().map(Suggestion::getText).toList()) : fallback)
                .completeOnTimeout(fallback, 1500, TimeUnit.MILLISECONDS);
        } catch (RuntimeException error) {
            return CompletableFuture.completedFuture(fallback);
        }
    }

    static Suggestions mentionResults(MentionText.Token token, Collection<String> local, Collection<String> remote) {
        var names = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        for (var source : List.of(local, remote)) {
            source.stream().filter(name -> MentionText.matches(name, token.prefix())).forEach(names::add);
        }
        var range = StringRange.between(token.start(), token.end());
        return new Suggestions(range, names.stream().limit(100).map(name -> new Suggestion(range, name)).toList());
    }

    public static void rememberSuggestedNames(Suggestions names) {
        names.getList().forEach(suggestion -> rememberPlayer(suggestion.getText(), null));
    }

    private static void rememberPlayer(String username, ChatMessage.Name name) {
        String key = ChatConfig.playerKey(username);
        if (name == null && OBSERVED_PLAYERS.containsKey(key)) {
            return;
        }
        OBSERVED_PLAYERS.put(key, name);
        if (OBSERVED_PLAYERS.size() > 1024) {
            OBSERVED_PLAYERS.pollFirstEntry();
        }
    }

    private static int[] mentionColors(String username) {
        String key = ChatConfig.playerKey(username);
        var name = OBSERVED_PLAYERS.get(key);
        if (name == null) {
            var connection = Minecraft.getInstance().getConnection();
            if (!OBSERVED_PLAYERS.containsKey(key) && !config.playerRanks.containsKey(key)
                && !config.playerPaints.containsKey(key)
                && (connection == null || connection.getPlayerInfoIgnoreCase(username) == null)) {
                return null;
            }
            name = new ChatMessage.Name(new ChatMessage.Identity(username, null), Component.literal(username),
                ChatMessage.PaintStatus.NONE, true);
        }
        return ChatFormatter.mentionColors(name, config);
    }

    public static FormattedCharSequence formatMentionInput(String full, String slice, int offset) {
        return config.formatChat && onPepeland() ? MentionText.inputFormat(full, slice, offset, ChatClient::mentionColors) : null;
    }

    public static Component formatTabName(Component row, PlayerInfo player) {
        if (!config.formatChat || !onPepeland()) {
            return row;
        }
        try {
            return TabNames.format(row, player.getProfile().name(), config);
        } catch (RuntimeException error) {
            return row;
        }
    }

    public static void withChatRestoreScope(String address, Runnable restore) {
        Boolean previous = RESTORING_PEPELAND_CHAT.get();
        RESTORING_PEPELAND_CHAT.set(isPepelandAddress(address));
        try {
            restore.run();
        } finally {
            if (previous == null) {
                RESTORING_PEPELAND_CHAT.remove();
            } else {
                RESTORING_PEPELAND_CHAT.set(previous);
            }
        }
    }

    static boolean formattingScope(BooleanSupplier connectedToPepeland) {
        Boolean restored = RESTORING_PEPELAND_CHAT.get();
        return restored == null ? connectedToPepeland.getAsBoolean() : restored;
    }

    public static void updateTab(Component header, Component footer) {
        if (onPepeland()) {
            tabHeader = header;
            tabFooter = footer;
            currentWorld = PepelandWorlds.fromTab(header, footer);
        }
    }

    static Component tabHeader() {
        return tabHeader;
    }

    static Component tabFooter() {
        return tabFooter;
    }

    public static void clearTab() {
        tabHeader = null;
        tabFooter = null;
        currentWorld = null;
    }

    public static void rememberWorld(GuiMessage entry) {
        if (currentWorld != null && entry.source() == GuiMessageSource.SYSTEM_SERVER && onPepeland()) {
            MESSAGE_WORLDS.put(entry, currentWorld);
        }
    }

    static boolean visibleServerMessage(Component message, ChatConfig config) {
        try {
            var notice = PresenceNotice.parse(message);
            return notice == null || notice.visible(config);
        } catch (RuntimeException error) {
            return true;
        }
    }

    static Screen settings(Screen parent) {
        return new SettingsScreen(parent, config.copy());
    }

    static void save(ChatConfig changed) throws IOException {
        changed.save(ChatConfig.path());
        config = changed.copy();
        if (onPepeland()) {
            Minecraft.getInstance().gui.hud.getChat().rescaleChat();
        }
    }
}
