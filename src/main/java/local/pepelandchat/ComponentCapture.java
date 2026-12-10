package local.pepelandchat;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import local.pepelandchat.mixin.ChatComponentAccessor;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.chat.GuiMessageSource;
import net.minecraft.resources.RegistryOps;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.ObjectContents;

import java.io.IOException;
import java.nio.file.Files;
import java.time.Instant;
import java.util.Optional;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

/** Records one explicitly requested matching component, with no chat history or packet dump. */
final class ComponentCapture {
    private static Request pending;

    private record Request(String marker, Instant until) {}

    static void register() {
        ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> pending = null);
        ClientReceiveMessageEvents.ALLOW_CHAT.register((message, signed, sender, type, time) -> {
            capture("chat", message, sender == null ? null : sender.name(), type);
            return true;
        });
        ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) -> {
            if (!overlay) {
                capture("game", message, null, null);
            }
            return true;
        });
    }

    static LiteralArgumentBuilder<FabricClientCommandSource> command() {
        return literal("capture").then(literal("tab").executes(context -> {
            var minecraft = Minecraft.getInstance();
            var connection = minecraft.getConnection();
            Component header = ChatClient.tabHeader();
            Component footer = ChatClient.tabFooter();
            if (!ChatClient.onPepeland() || connection == null || (header == null && footer == null)) {
                context.getSource().sendError(Component.literal("Компоненты TAB ещё не получены."));
                return 0;
            }
            var data = new JsonObject();
            data.addProperty("event", "tab");
            try {
                var ops = RegistryOps.create(JsonOps.INSTANCE, connection.registryAccess());
                encodeTabPart(data, "header", header, ops);
                encodeTabPart(data, "footer", footer, ops);
                writeCapture(minecraft, data);
                return 1;
            } catch (IOException | RuntimeException error) {
                context.getSource().sendError(Component.literal("Не удалось сохранить компоненты TAB."));
                return 0;
            }
        })).then(literal("cancel").executes(context -> {
            pending = null;
            context.getSource().sendFeedback(Component.literal("Захват отменён."));
            return 1;
        })).then(literal("next").then(argument("marker", StringArgumentType.greedyString()).executes(context -> {
            if (!ChatClient.onPepeland()) {
                context.getSource().sendError(Component.literal("Захват доступен только на PepeLand."));
                return 0;
            }
            String marker = StringArgumentType.getString(context, "marker").strip();
            if (marker.length() < 3 || marker.length() > 80) {
                context.getSource().sendError(Component.literal("Введите маркер длиной от 3 до 80 символов."));
                return 0;
            }
            pending = new Request(marker, Instant.now().plusSeconds(60));
            context.getSource().sendFeedback(Component.literal(
                "В течение 60 секунд совпадение сохранится локально вместе с текстом, подсказками и действиями."
            ));
            return 1;
        }))).then(literal("displayed").executes(context -> {
            context.getSource().sendError(Component.literal(
                "Укажите часть строки: /pplchat capture displayed <фрагмент сообщения>."
            ));
            return 0;
        }).then(argument("marker", StringArgumentType.greedyString()).executes(context -> {
            if (!ChatClient.onPepeland()) {
                context.getSource().sendError(Component.literal("Захват доступен только на PepeLand."));
                return 0;
            }
            String marker = StringArgumentType.getString(context, "marker").strip();
            if (marker.length() < 3 || marker.length() > 80) {
                context.getSource().sendError(Component.literal("Введите маркер длиной от 3 до 80 символов."));
                return 0;
            }
            var minecraft = Minecraft.getInstance();
            var chat = (ChatComponentAccessor) minecraft.gui.hud.getChat();
            for (var entry : chat.pepelandChat$getAllMessages()) {
                if (entry.source() != GuiMessageSource.SYSTEM_CLIENT && entry.content().getString().contains(marker)) {
                    save(minecraft, "hud:" + entry.source().name(), entry.content(), null, null);
                    return 1;
                }
            }
            context.getSource().sendError(Component.literal("Строка с таким маркером не найдена."));
            return 0;
        })));
    }

    private static void capture(String event, Component message, String username, ChatType.Bound type) {
        Request request = pending;
        if (request == null) {
            return;
        }
        if (Instant.now().isAfter(request.until()) || !ChatClient.onPepeland()) {
            pending = null;
            return;
        }
        if (!message.getString().contains(request.marker())) {
            return;
        }
        pending = null;
        save(Minecraft.getInstance(), event, message, username, type);
    }

    private static void save(Minecraft minecraft, String event, Component message, String username, ChatType.Bound type) {
        try {
            var connection = minecraft.getConnection();
            if (connection == null) {
                return;
            }
            var ops = RegistryOps.create(JsonOps.INSTANCE, connection.registryAccess());
            var data = new JsonObject();
            data.addProperty("event", event);
            if (!event.startsWith("hud:")) {
                data.addProperty("hasSenderProfile", username != null);
            }
            if (username != null) {
                data.addProperty("senderName", username);
            }
            if (type != null) {
                type.chatType().unwrapKey().ifPresent(key -> data.addProperty("chatType", key.identifier().toString()));
                data.add("boundName", ComponentSerialization.CODEC.encodeStart(ops, type.name()).getOrThrow());
                if (type.targetName().isPresent()) {
                    data.add("boundTargetName", ComponentSerialization.CODEC.encodeStart(ops, type.targetName().get()).getOrThrow());
                }
            }
            encodeComponent(data, message, ops);
            writeCapture(minecraft, data);
        } catch (IOException | RuntimeException error) {
            feedback(minecraft, "Не удалось сохранить компонент чата.");
        }
    }

    private static void encodeTabPart(JsonObject data, String key, Component part, DynamicOps<JsonElement> ops) {
        if (part != null) {
            var encoded = new JsonObject();
            encodeComponent(encoded, part, ops);
            data.add(key, encoded);
        }
    }

    private static void writeCapture(Minecraft minecraft, JsonObject data) throws IOException {
        var directory = ChatConfig.path().resolveSibling("pepeland-chat-captures");
        Files.createDirectories(directory);
        String json = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(data);
        var file = Files.createTempFile(directory, "component-", ".json");
        try {
            Files.writeString(file, json);
        } catch (IOException error) {
            Files.deleteIfExists(file);
            throw error;
        }
        String label = data.has("diagnosticTree") ? "Структура компонента сохранена в " : "Компонент сохранён в ";
        feedback(minecraft, label + "config/pepeland-chat-captures/" + file.getFileName());
    }

    static void encodeComponent(JsonObject capture, Component component, DynamicOps<JsonElement> ops) {
        tryEncode(ComponentSerialization.CODEC, component, ops).ifPresentOrElse(
            value -> capture.add("component", value),
            () -> capture.add("diagnosticTree", snapshot(component, ops)));
    }

    private static JsonObject snapshot(Component component, DynamicOps<JsonElement> ops) {
        var result = new JsonObject();
        var content = component.getContents();
        result.addProperty("contentsClass", content.getClass().getName());
        tryEncode(ComponentSerialization.CODEC, component.plainCopy(), ops)
            .ifPresent(value -> result.add("contents", value));
        if (content instanceof ObjectContents object) {
            result.addProperty("objectClass", object.contents().getClass().getName());
            object.fallback().ifPresent(fallback -> result.add("fallback", snapshot(fallback, ops)));
        }
        Style style = component.getStyle();
        tryEncode(Style.Serializer.CODEC, style, ops).ifPresentOrElse(
            value -> result.add("style", value), () -> {
                result.addProperty("fontClass", style.getFont().getClass().getName());
                tryEncode(Style.Serializer.CODEC, style.withFont(FontDescription.DEFAULT), ops)
                    .ifPresent(value -> result.add("styleWithDefaultFont", value));
                if (style.getFont() instanceof FontDescription.Resource font) {
                    result.addProperty("font", font.id().toString());
                }
                if (style.getColor() != null) {
                    result.addProperty("color", style.getColor().serialize());
                }
                if (style.getClickEvent() != null) {
                    result.addProperty("clickAction", style.getClickEvent().action().toString());
                }
                if (style.getHoverEvent() != null) {
                    result.addProperty("hoverAction", style.getHoverEvent().action().toString());
                }
            });
        var siblings = new JsonArray();
        for (Component sibling : component.getSiblings()) {
            siblings.add(snapshot(sibling, ops));
        }
        if (!siblings.isEmpty()) {
            result.add("siblings", siblings);
        }
        return result;
    }

    private static <T> Optional<JsonElement> tryEncode(Codec<T> codec, T value, DynamicOps<JsonElement> ops) {
        try {
            return codec.encodeStart(ops, value).result();
        } catch (RuntimeException error) {
            return Optional.empty();
        }
    }

    private static void feedback(Minecraft minecraft, String message) {
        minecraft.schedule(() -> minecraft.gui.hud.getChat().addClientSystemMessage(Component.literal(message)));
    }
}
