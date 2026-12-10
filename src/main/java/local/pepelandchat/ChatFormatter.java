package local.pepelandchat;

import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;

import static local.pepelandchat.ChatMessage.*;

final class ChatFormatter {
    private static final Pattern PRIVATE_GLYPHS = Pattern.compile("\\p{Co}+");
    private static final FontDescription.Resource UNIFORM_FONT =
        new FontDescription.Resource(Identifier.fromNamespaceAndPath("minecraft", "uniform"));
    private static final FontDescription.Resource WORLD_FONT = new FontDescription.Resource(
        Identifier.fromNamespaceAndPath("pepeland_chat_customizer", "worlds")
    );

    static boolean visible(Kind kind, ChatConfig config) {
        return switch (kind) {
            case JOIN -> config.showJoin;
            case QUIT -> config.showQuit;
            case FRIEND_JOIN, FRIEND_QUIT -> config.showFriends;
            case DEATH -> config.showDeaths;
            default -> true;
        };
    }

    Component format(ChatMessage message, ChatConfig config) {
        if (!config.formatChat) {
            return message.original();
        }
        try {
            return switch (message.kind()) {
                case PLAYER, PRIVATE_IN, PRIVATE_OUT -> formatChat(message, config, null, null, name -> null);
                case JOIN -> Component.empty().append(colored("[+] ", 0x55FF55)).append(nickname(message, config));
                case QUIT -> Component.empty().append(colored("[-] ", 0xFF5555)).append(nickname(message, config));
                case FRIEND_JOIN, FRIEND_QUIT -> Component.empty()
                    .append(colored("[Друзья] ", 0x55FF55)).append(nickname(message, config))
                    .append(colored(message.kind() == Kind.FRIEND_JOIN ? " зашёл на сервер." : " вышел с сервера.", 0xAAAAAA));
                case BROADCAST -> Component.empty()
                    .append(colored("[", 0xFFAA00)).append(colored("Объявление", 0xAA0000))
                    .append(colored("] ", 0xFFAA00)).append(body(message, 0x55FF55, name -> null));
                case DEATH -> body(message, 0xAAAAAA, name -> null);
                case UNKNOWN -> message.original();
            };
        } catch (RuntimeException error) {
            return message.original();
        }
    }

    Component formatPublicChat(PepelandParser.Parsed parsed, ChatConfig config) {
        return formatPublicChat(parsed, config, name -> null);
    }

    Component formatPublicChat(PepelandParser.Parsed parsed, ChatConfig config, Function<String, int[]> playerColors) {
        if (!config.formatChat) {
            return parsed.message().original();
        }
        Component formatted = formatChat(parsed.message(), config, parsed.lineHead(), parsed.nameHead(), playerColors);
        Component timestamp = parsed.timestamp();
        if (timestamp == null) {
            return formatted;
        }
        var line = Component.empty().append(timestamp);
        if (timestamp.getString().endsWith("]")) {
            line.append(" ");
        }
        return line.append(formatted);
    }

    private Component formatChat(ChatMessage message, ChatConfig config, Component lineHead, Component nameHead,
                                    Function<String, int[]> playerColors) {
        MutableComponent line = Component.empty();
        int color = message.channel().color;
        if (lineHead != null) {
            line.append(lineHead).append(" ");
        }
        if (message.kind() == Kind.PRIVATE_IN || message.kind() == Kind.PRIVATE_OUT) {
            line.append(colored(message.kind() == Kind.PRIVATE_OUT ? "[ЛС] Я → " : "[ЛС] ", color));
        }

        ChatConfig.World definition = worldDefinition(message, config);
        Component world = world(definition, message.originalWorld(), config.worldMode);
        if (world != null) {
            line.append(world);
            if (definition == null || config.worldMode == ChatConfig.WorldMode.ICON && definition.glyph() != null) {
                line.append(" ");
            }
        }

        if (nameHead != null) {
            line.append(nameHead).append(" ");
        }
        line.append(nickname(message, config));
        badges(message).forEach(badge -> line.append(" ").append(badge));
        return line.append(" ").append(colored("➠", color)).append(" ").append(body(message, color, playerColors));
    }

    private Component nickname(ChatMessage message, ChatConfig config) {
        Name name = message.name();
        String username = name.identity().username();
        String rankId = config.playerRanks.get(ChatConfig.playerKey(username));
        ChatConfig.Rank rank = rankId == null ? null : config.ranks.get(rankId);
        MutableComponent result = Component.empty().append(rankPrefix(username, config));
        Component original = name.display();
        Component styled = original;
        ChatConfig.Paint selected = nicknamePaint(name, config);
        int length = name.paintable() ? literalLength(original, Style.EMPTY) : -1;
        if (selected != null && length > 0) {
            int[] colors = selected.colors().stream().mapToInt(ChatConfig::rgb).toArray();
            styled = paint(original, colors, selected.mode(), length, new AtomicInteger(),
                name.paintStatus() == PaintStatus.PRIVATE_DECORATION);
        }

        MutableComponent details = Component.literal("Ник: " + username + "\nИсходное имя: ").append(original);
        if (rank != null) {
            details.append("\nЛокальный ранг: " + rank.label());
        }
        var badges = badges(message);
        if (!badges.isEmpty()) {
            details.append("\nБаджи:");
            badges.forEach(badge -> details.append(" ").append(badge));
        }
        var definition = worldDefinition(message, config);
        if (definition != null) {
            details.append("\nМир: " + definition.name());
        } else if (message.originalWorld() != null) {
            details.append("\nМир: ").append(message.originalWorld());
        }
        return result.append(addHover(styled, Style.EMPTY, details));
    }

    static Component rankPrefix(String username, ChatConfig config) {
        String rankId = config.playerRanks.get(ChatConfig.playerKey(username));
        ChatConfig.Rank rank = rankId == null ? null : config.ranks.get(rankId);
        if (rank == null || !config.rankLetters) {
            return Component.empty();
        }
        String color = config.prefixColor(rankId);
        if (color == null) {
            color = config.rankColors.getOrDefault(config.palette, Map.of()).get(rankId);
        }
        return color == null ? Component.literal(rank.symbol()) : colored(rank.symbol(), ChatConfig.rgb(color));
    }

    static ChatConfig.Paint nicknamePaint(Name name, ChatConfig config) {
        String key = ChatConfig.playerKey(name.identity().username());
        var local = config.playerPaints.get(key);
        if (local != null) {
            return local;
        }
        var palette = config.rankColors.getOrDefault(config.palette, Map.of());
        String rankId = config.playerRanks.get(key);
        boolean staff = config.isStaffRank(rankId);
        boolean noPaint = name.paintStatus() == PaintStatus.NONE || name.paintStatus() == PaintStatus.PRIVATE_DECORATION;
        if (config.nickMode == ChatConfig.NickMode.TEAL && (staff || noPaint)) {
            return new ChatConfig.Paint(ChatConfig.ColorMode.GRADIENT, List.of("&3"));
        }
        String rankColor = staff ? palette.get(rankId) : null;
        if (config.nickMode == ChatConfig.NickMode.RANK && rankColor != null) {
            return new ChatConfig.Paint(ChatConfig.ColorMode.GRADIENT, List.of(rankColor));
        }
        return noPaint ? new ChatConfig.Paint(ChatConfig.ColorMode.GRADIENT, List.of(palette.getOrDefault("default", "&3"))) : null;
    }

    static int[] paintColors(ChatConfig.Paint paint, int length) {
        int[] stops = paint.colors().stream().mapToInt(ChatConfig::rgb).toArray();
        int[] result = new int[length];
        for (int i = 0; i < length; i++) {
            result[i] = colorAt(stops, paint.mode(), i, length);
        }
        return result;
    }

    static int[] mentionColors(Name name, ChatConfig config) {
        int length = name.identity().username().length();
        ChatConfig.Paint paint = nicknamePaint(name, config);
        if (paint != null) {
            return paintColors(paint, length);
        }
        var colors = new ArrayList<Integer>(length);
        int fallback = ChatConfig.rgb(config.rankColors.getOrDefault(config.palette, Map.of()).getOrDefault("default", "&3"));
        name.display().visit((style, text) -> {
            for (int i = 0; i < text.length(); i++) {
                colors.add(style.getColor() == null ? fallback : style.getColor().getValue());
            }
            return Optional.empty();
        }, Style.EMPTY);
        return colors.size() == length ? colors.stream().mapToInt(Integer::intValue).toArray() : null;
    }

    private static List<Component> badges(ChatMessage message) {
        var badges = new ArrayList<Component>(message.serverBadges());
        badges.addAll(message.figuraBadges());
        return badges;
    }

    private static ChatConfig.World worldDefinition(ChatMessage message, ChatConfig config) {
        return message.worldId() == null ? null : config.worlds.get(message.worldId());
    }

    private static Component world(ChatConfig.World world, Component original, ChatConfig.WorldMode mode) {
        if (world == null) {
            return original;
        }
        int color = ChatConfig.rgb(world.color());
        if (mode == ChatConfig.WorldMode.ICON && world.glyph() != null) {
            return Component.literal(world.glyph()).withStyle(style -> style.withColor(color).withFont(WORLD_FONT)
                .withHoverEvent(new HoverEvent.ShowText(Component.literal(world.name()))));
        }
        return Component.empty().append(colored("[", 0xFFFFFF)).append(colored(world.tag(), color)).append(colored("]", 0xFFFFFF));
    }

    private static Component body(ChatMessage message, int color, Function<String, int[]> playerColors) {
        MutableComponent body = Component.empty();
        var textByPart = new ArrayList<String>(message.body().size());
        var visible = new StringBuilder();
        for (BodyPart part : message.body()) {
            Component item = part.component();
            Style style = item.getStyle();
            String text = item.getSiblings().isEmpty() && item.getContents() instanceof PlainTextContents literal
                && vanillaTextFont(style) && !(style.getClickEvent() instanceof ClickEvent.OpenUrl)
                && literal.text().indexOf('§') < 0 ? literal.text() : null;
            textByPart.add(text);
            // A slash blocks nickname matches across objects and links.
            visible.append(text == null ? "/" : text);
        }
        int[] mentions = MentionText.colors(visible.toString(), playerColors);
        int offset = 0;
        for (int i = 0; i < textByPart.size(); i++) {
            BodyPart part = message.body().get(i);
            Component item = part.component();
            String text = textByPart.get(i);
            if (text == null) {
                body.append(item);
                offset++;
                continue;
            }
            int[] colors = mentionSlice(mentions, offset, offset + text.length());
            offset += text.length();
            Style style = item.getStyle();
            if (part.ordinaryText()
                && (message.channel() == Channel.PRIVATE ? vanillaTextFont(style)
                    : style.getFont().equals(FontDescription.DEFAULT) && style.getClickEvent() == null
                        && style.getHoverEvent() == null && style.getInsertion() == null)) {
                appendOrdinaryText(body, style, text, color, colors);
            } else {
                body.append(colors == null ? item : MentionText.coloredText(text, style, colors));
            }
        }
        return body;
    }

    static boolean vanillaTextFont(Style style) {
        return FontDescription.DEFAULT.equals(style.getFont()) || UNIFORM_FONT.equals(style.getFont());
    }

    private static int[] mentionSlice(int[] colors, int start, int end) {
        for (int i = start; colors != null && i < end; i++) {
            if (colors[i] >= 0) {
                return Arrays.copyOfRange(colors, start, end);
            }
        }
        return null;
    }

    private static void appendOrdinaryText(MutableComponent body, Style originalStyle, String text, int color,
                                           int[] colors) {
        Style channelStyle = originalStyle.withColor(color);
        var glyphs = PRIVATE_GLYPHS.matcher(text);
        if (!glyphs.find()) {
            body.append(MentionText.coloredText(text, channelStyle, colors));
            return;
        }
        int position = 0;
        do {
            if (position < glyphs.start()) {
                String chunk = text.substring(position, glyphs.start());
                body.append(MentionText.coloredText(chunk, channelStyle, mentionSlice(colors, position, glyphs.start())));
            }
            body.append(Component.literal(glyphs.group()).setStyle(originalStyle));
            position = glyphs.end();
        } while (glyphs.find());
        if (position < text.length()) {
            String chunk = text.substring(position);
            body.append(MentionText.coloredText(chunk, channelStyle, mentionSlice(colors, position, text.length())));
        }
    }

    private static int literalLength(Component component, Style parent) {
        Style style = component.getStyle().applyTo(parent);
        if (!(component.getContents() instanceof PlainTextContents literal)
            || !style.getFont().equals(FontDescription.DEFAULT) || hasGlyph(literal.text())) {
            return -1;
        }
        int total = literal.text().codePointCount(0, literal.text().length());
        for (Component sibling : component.getSiblings()) {
            int span = literalLength(sibling, style);
            if (span < 0) {
                return -1;
            }
            total += span;
        }
        return total;
    }

    private static boolean hasGlyph(String value) {
        return value.codePoints().anyMatch(code -> Character.getType(code) == Character.PRIVATE_USE || code == 0x00A7);
    }

    private static MutableComponent paint(Component source, int[] stops, ChatConfig.ColorMode mode, int length,
                                          AtomicInteger offset, boolean removeBold) {
        Style style = source.getStyle();
        MutableComponent painted = Component.empty().setStyle(removeBold ? style.withBold(false) : style);
        String text = ((PlainTextContents) source.getContents()).text();
        text.codePoints().forEach(code -> painted.append(Component.literal(Character.toString(code))
            .withColor(colorAt(stops, mode, offset.getAndIncrement(), length))));
        for (Component sibling : source.getSiblings()) {
            painted.append(paint(sibling, stops, mode, length, offset, removeBold));
        }
        return painted;
    }

    static int colorAt(int[] stops, ChatConfig.ColorMode mode, int index, int length) {
        if (mode == ChatConfig.ColorMode.ALTERNATING) {
            return stops[index % stops.length];
        }
        if (stops.length == 1 || length <= 1) {
            return stops[0];
        }
        double position = (double) index * (stops.length - 1) / (length - 1);
        int lower = Math.min((int) position, stops.length - 2);
        double fraction = position - lower;
        int result = 0;
        for (int shift : new int[]{16, 8, 0}) {
            int from = (stops[lower] >> shift) & 255;
            int to = (stops[lower + 1] >> shift) & 255;
            result |= (int) Math.round(from + (to - from) * fraction) << shift;
        }
        return result;
    }

    private static Component addHover(Component source, Style parent, Component details) {
        Style style = source.getStyle().applyTo(parent);
        HoverEvent hover = style.getHoverEvent();
        MutableComponent copy = source.plainCopy().setStyle(source.getStyle());
        if (hover == null || hover instanceof HoverEvent.ShowText) {
            Component content = details;
            if (hover instanceof HoverEvent.ShowText text) {
                content = Component.empty().append(text.value()).append("\n").append(details);
            }
            copy.setStyle(source.getStyle().withHoverEvent(new HoverEvent.ShowText(content)));
        }
        for (Component sibling : source.getSiblings()) {
            copy.append(addHover(sibling, style, details));
        }
        return copy;
    }

    private static MutableComponent colored(String value, int color) {
        return Component.literal(value).withColor(color);
    }
}
