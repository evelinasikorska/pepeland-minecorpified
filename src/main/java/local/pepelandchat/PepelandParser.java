package local.pepelandchat;

import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.ObjectContents;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.objects.PlayerSprite;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static local.pepelandchat.ChatMessage.*;

/** Matches the component structure of captured PepeLand 11 public chat. */
final class PepelandParser {
    private static final Pattern TELL = Pattern.compile("/tell ([A-Za-z0-9_]{1,16}) ");
    private static final Pattern HEADER = Pattern.compile("\\h*(?:(\\[Мир: [^\\[\\]\\r\\n]+])\\h+)?(?:(\\[G])(?:\\h+|$))?");
    private static final Pattern SHORT_WORLD_HEADER = Pattern.compile(
        "\\h*(\\[(МП1|МП2|МФ|ТЗ|МР1|МР2|Лобби|МР|Арты|Энд)])\\h*\\[G](?:\\h+|$)");
    private static final Pattern TIMESTAMP = Pattern.compile("\\[(?:[01][0-9]|2[0-3]):[0-5][0-9](?::[0-5][0-9])?]\\h*");
    private static final Pattern TOKENS = Pattern.compile("\\S+", Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern GLYPH = Pattern.compile("\\X");
    private static final Pattern PRIVATE = Pattern.compile(
        "^✉✉✉\\h+\\[(?:Вы\\h+→(?:\\h+|(?=\uFFFC))([^\\]\\r\\n]+)|([^\\]\\r\\n]+)\\h+→\\h+Вы)]: ");
    private static final Pattern PLAYER_NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final int PRIVATE_HEADER_COLOR = 0x22D3EE;
    private static final FontDescription.Resource FIGURA_BADGE =
        new FontDescription.Resource(Identifier.fromNamespaceAndPath("figura", "badges"));

    record Parsed(ChatMessage message, Component lineHead, Component nameHead, Component timestamp) {}
    private record Prefix(Channel channel, String worldId, Component world, List<Component> badges,
                          Component lineHead, Component nameHead) {}
    private record Nickname(Name name, int start, int offset) {}
    private record Span(Component component, String text) {
        Style style() { return component.getStyle(); }
        boolean isSpace() { return text != null && text.isBlank(); }
        boolean isHead() {
            // A styled visit turns the object into a placeholder plus its client-side sprite font.
            return component.getContents() instanceof ObjectContents object && object.contents() instanceof PlayerSprite
                || "\uFFFC".equals(text) && style().getFont() instanceof FontDescription.PlayerSprite;
        }
    }

    Parsed parse(Component original) {
        return parse(original, null, null);
    }

    Parsed parse(Component original, String self, String inferredWorld) {
        return parse(original, self, inferredWorld, false);
    }

    Parsed parse(Component original, String self, String inferredWorld, boolean pplMiniLoaded) {
        var spans = new ArrayList<Span>();
        collect(original, Style.EMPTY, spans);
        Component timestamp = null;
        if (pplMiniLoaded && !spans.isEmpty()) {
            int index = spans.getFirst().isHead() ? 1 : 0;
            while (index < spans.size() && spans.get(index).isSpace()) {
                index++;
            }
            if (index < spans.size()) {
                Span candidate = spans.get(index);
                var color = candidate.style().getColor();
                if (candidate.text() != null && color != null && color.getValue() == 0xAAAAAA
                    && plainStyle(candidate.style()) && TIMESTAMP.matcher(candidate.text()).matches()) {
                    timestamp = spans.remove(index).component();
                }
            }
        }
        if (self != null && !spans.isEmpty()) {
            int start = spans.getFirst().isHead() ? 1 : 0;
            Component lineHead = start == 1 ? spans.getFirst().component() : null;
            while (start < spans.size() && spans.get(start).isSpace()) {
                start++;
            }
            if (start < spans.size() && spans.get(start).text() != null && spans.get(start).text().startsWith("✉")) {
                return readPrivate(original, self, spans.subList(start, spans.size()), lineHead, timestamp);
            }
        }
        int separator = findSeparator(spans);
        if (separator < 0) {
            return null;
        }

        var figura = new ArrayList<Component>();
        int nameEnd = separator;
        while (nameEnd > 0) {
            Span span = spans.get(nameEnd - 1);
            if (!span.isSpace() && !(span.text() != null && FIGURA_BADGE.equals(span.style().getFont()))) {
                break;
            }
            nameEnd--;
        }
        for (int i = nameEnd; i < separator; i++) {
            Span span = spans.get(i);
            if (FIGURA_BADGE.equals(span.style().getFont())) {
                addFiguraBadges(figura, span);
            } else if (!plainStyle(span.style()) && sender(span.style()) == null) {
                return null;
            }
        }
        Nickname nickname = findNickname(spans, nameEnd);
        if (nickname == null) {
            return null;
        }
        Prefix prefix = readPrefix(spans, nickname, pplMiniLoaded);
        if (prefix == null) {
            return null;
        }

        var body = new ArrayList<BodyPart>();
        Span first = spans.get(separator);
        if (first.text().length() > 2) {
            body.add(new BodyPart(slice(first, 2, first.text().length()), false));
        }
        for (int i = separator + 1; i < spans.size(); i++) {
            Span span = spans.get(i);
            Style style = span.style();
            boolean ordinary = span.text() != null && plainStyle(style) && style.getColor() != null
                && style.getColor().getValue() == 0xFFFFFF;
            body.add(new BodyPart(span.component(), ordinary));
        }
        if (body.isEmpty()) {
            return null;
        }
        Name display = nickname.name();
        String worldId = prefix.world() == null ? inferredWorld : prefix.worldId();
        return new Parsed(new ChatMessage(original, prefix.channel(), Kind.PLAYER, worldId, prefix.world(),
            display.identity(), null, display, prefix.badges(), List.copyOf(figura), List.copyOf(body)),
            prefix.lineHead(), prefix.nameHead(), timestamp);
    }

    private static Parsed readPrivate(Component original, String self, List<Span> spans, Component lineHead, Component timestamp) {
        var prefix = new ArrayList<Span>();
        var text = new StringBuilder();
        int bodySpan = 0;
        for (; bodySpan < spans.size() && text.length() < 256; bodySpan++) {
            Span span = spans.get(bodySpan);
            if (span.isHead()) {
                span = new Span(span.component(), "\uFFFC");
            } else if (span.text() == null) {
                break;
            }
            prefix.add(span);
            text.append(span.text());
            if (text.indexOf("]: ") >= 0) {
                bodySpan++;
                break;
            }
        }
        var match = PRIVATE.matcher(text);
        if (!match.lookingAt()) {
            return null;
        }
        boolean outgoing = match.group(1) != null;
        int peerGroup = outgoing ? 1 : 2;
        var peer = range(prefix, match.start(peerGroup), match.end(peerGroup));
        Component head = null;
        var figura = new ArrayList<Component>();
        var parts = new ArrayList<Span>();
        var peerText = new StringBuilder();
        for (Component part : peer.getSiblings()) {
            var span = new Span(part, part.getContents() instanceof PlainTextContents literal ? literal.text() : null);
            if (span.isHead() && head == null) {
                head = part;
            } else if (span.text() == null || span.text().indexOf('\uFFFC') >= 0) {
                return null;
            } else if (FIGURA_BADGE.equals(part.getStyle().getFont())) {
                addFiguraBadges(figura, span);
            } else {
                parts.add(span);
                peerText.append(span.text());
            }
        }
        var tokens = TOKENS.matcher(peerText);
        var badges = new ArrayList<Component>();
        Component display = null;
        String username = null;
        while (tokens.find()) {
            String token = tokens.group();
            var part = range(parts, tokens.start(), tokens.end());
            if (PLAYER_NAME.matcher(token).matches()) {
                if (display != null) {
                    return null;
                }
                for (Component piece : part.getSiblings()) {
                    String owner = sender(piece.getStyle());
                    if (owner != null && !owner.equalsIgnoreCase(token)) {
                        return null;
                    }
                }
                display = part;
                username = token;
            } else if (GLYPH.matcher(token).matches() && token.codePoints().noneMatch(Character::isISOControl)) {
                badges.add(part);
            } else {
                return null;
            }
        }
        if (display == null) {
            return null;
        }
        var body = new ArrayList<BodyPart>();
        String peerName = username;
        range(prefix, match.end(), text.length()).getSiblings().forEach(part -> body.add(privateBodyPart(part, peerName)));
        for (int i = bodySpan; i < spans.size(); i++) {
            body.add(privateBodyPart(spans.get(i).component(), peerName));
        }
        if (body.isEmpty()) {
            return null;
        }
        var ownIdentity = new Identity(self, null);
        var peerIdentity = new Identity(username, null);
        boolean nativeDecoration = display.getSiblings().stream().allMatch(part -> {
            Style style = part.getStyle();
            return style.isBold() && FontDescription.DEFAULT.equals(style.getFont()) && style.getColor() != null
                && style.getColor().getValue() == PRIVATE_HEADER_COLOR;
        });
        var name = new Name(peerIdentity, display, nativeDecoration ? PaintStatus.PRIVATE_DECORATION : PaintStatus.UNKNOWN, true);
        return new Parsed(new ChatMessage(original, Channel.PRIVATE, outgoing ? Kind.PRIVATE_OUT : Kind.PRIVATE_IN, null, null,
            outgoing ? ownIdentity : peerIdentity, outgoing ? peerIdentity : ownIdentity, name, List.copyOf(badges),
            List.copyOf(figura), List.copyOf(body)), lineHead, head, timestamp);
    }

    private static BodyPart privateBodyPart(Component part, String peer) {
        Style style = part.getStyle();
        ClickEvent click = style.getClickEvent();
        String insertion = style.getInsertion();
        boolean plain = part.getContents() instanceof PlainTextContents && ChatFormatter.vanillaTextFont(style)
            && !style.isUnderlined() && !style.isObfuscated()
            && (style.getHoverEvent() == null || style.getHoverEvent() instanceof HoverEvent.ShowText)
            && (insertion == null || replyCommand(insertion, peer)
                || click instanceof ClickEvent.CopyToClipboard copy && insertion.equals(copy.value()))
            && privateTextAction(click, peer)
            && (style.getColor() == null || style.getColor().getValue() == 0xFFFFFF);
        return new BodyPart(part, plain);
    }

    private static boolean privateTextAction(ClickEvent click, String peer) {
        if (click == null || click instanceof ClickEvent.CopyToClipboard) {
            return true;
        }
        return switch (click) {
            case ClickEvent.SuggestCommand suggest -> replyCommand(suggest.command(), peer);
            case ClickEvent.RunCommand run -> replyCommand(run.command(), peer);
            default -> false;
        };
    }

    private static boolean replyCommand(String command, String peer) {
        String[] parts = command.strip().split("\\s+", 3);
        return parts[0].equalsIgnoreCase("/r") || parts[0].equalsIgnoreCase("/reply")
            || parts.length >= 2 && parts[1].equalsIgnoreCase(peer)
                && (parts[0].equalsIgnoreCase("/tell") || parts[0].equalsIgnoreCase("/msg") || parts[0].equalsIgnoreCase("/w"));
    }

    private static int findSeparator(List<Span> spans) {
        for (int i = 0; i < spans.size(); i++) {
            Span span = spans.get(i);
            Style style = span.style();
            String text = span.text();
            if (text == null || !plainStyle(style) || style.getColor() == null || style.getColor().getValue() != 0xA3A3A3) {
                continue;
            }
            // An inline player portrait can start the message body immediately after the colon.
            if (text.startsWith(": ") || text.equals(":") && i + 1 < spans.size() && spans.get(i + 1).isHead()) {
                return i;
            }
        }
        return -1;
    }

    private static Nickname findNickname(List<Span> spans, int end) {
        if (end == 0) {
            return null;
        }
        String username = sender(spans.get(end - 1).style());
        if (username == null) {
            return null;
        }

        int remaining = username.length();
        for (int i = end - 1; i >= 0; i--) {
            Span span = spans.get(i);
            String text = span.text();
            if (text == null || !username.equalsIgnoreCase(sender(span.style()))) {
                return null;
            }
            int count = Math.min(text.length(), remaining);
            int offset = text.length() - count;
            remaining -= count;
            if (!username.regionMatches(true, remaining, text, offset, count)) {
                return null;
            }
            if (remaining == 0) {
                if (offset > 0 && !Character.isWhitespace(text.codePointBefore(offset))) {
                    return null;
                }
                var name = Component.empty().append(slice(span, offset, text.length()));
                boolean standardPaint = hasStandardPaint(span.style());
                for (int part = i + 1; part < end; part++) {
                    name.append(spans.get(part).component());
                    standardPaint &= hasStandardPaint(spans.get(part).style());
                }
                var identity = new Identity(username, null);
                return new Nickname(new Name(identity, name, standardPaint ? PaintStatus.NONE : PaintStatus.UNKNOWN, true),
                    i, offset);
            }
        }
        return null;
    }

    private static Prefix readPrefix(List<Span> spans, Nickname nickname, boolean pplMiniLoaded) {
        var prefix = new ArrayList<Span>();
        var text = new StringBuilder();
        Component lineHead = null;
        Component nameHead = null;
        for (int i = 0; i < nickname.start(); i++) {
            Span span = spans.get(i);
            if (span.isHead()) {
                if (lineHead == null && text.toString().isBlank()) {
                    lineHead = span.component();
                } else if (nameHead == null) {
                    nameHead = span.component();
                } else {
                    return null;
                }
            } else if (span.text() != null) {
                String owner = sender(span.style());
                if (owner != null && !nickname.name().identity().username().equalsIgnoreCase(owner)) {
                    return null;
                }
                prefix.add(span);
                text.append(span.text());
            } else {
                return null;
            }
        }
        if (nickname.offset() > 0) {
            Span span = spans.get(nickname.start());
            String left = span.text().substring(0, nickname.offset());
            prefix.add(new Span(slice(span, 0, nickname.offset()), left));
            text.append(left);
        }

        var shortMarker = SHORT_WORLD_HEADER.matcher(text);
        boolean shortened = pplMiniLoaded && shortMarker.lookingAt();
        var marker = shortened ? shortMarker : HEADER.matcher(text);
        if (!shortened && (!marker.lookingAt() || marker.group(1) != null && marker.group(2) == null)) {
            return null;
        }
        for (Component part : range(prefix, 0, marker.end()).getSiblings()) {
            if (!part.getString().isBlank() && !plainStyle(part.getStyle())) {
                return null;
            }
        }
        Channel channel = shortened || marker.group(2) != null ? Channel.GLOBAL : Channel.LOCAL;
        String worldLabel = marker.group(1);
        String worldId = shortened ? shortWorldId(marker.group(2))
            : worldLabel == null ? null : PepelandWorlds.id(worldLabel.substring(6, worldLabel.length() - 1));
        Component world = worldLabel == null ? null : range(prefix, marker.start(1), marker.end(1));
        var badges = new ArrayList<Component>();
        var tokens = TOKENS.matcher(text).region(marker.end(), text.length());
        while (tokens.find()) {
            String token = tokens.group();
            if (!GLYPH.matcher(token).matches() || token.codePoints().anyMatch(Character::isISOControl)) {
                return null;
            }
            badges.add(range(prefix, tokens.start(), tokens.end()));
        }
        return new Prefix(channel, worldId, world, List.copyOf(badges), lineHead, nameHead);
    }

    private static String shortWorldId(String label) {
        return switch (label) {
            case "МП1" -> "build1";
            case "МП2" -> "build2";
            case "МФ" -> "farms";
            case "ТЗ" -> "trade";
            case "МР1" -> "resources1";
            case "МР2" -> "resources2";
            case "Лобби" -> "lobby";
            default -> null;
        };
    }

    private static MutableComponent range(List<Span> spans, int from, int to) {
        MutableComponent result = Component.empty();
        int cursor = 0;
        for (Span span : spans) {
            int end = cursor + span.text().length();
            if (cursor >= to) {
                break;
            }
            if (end > from) {
                result.append(slice(span, Math.max(0, from - cursor), Math.min(end, to) - cursor));
            }
            cursor = end;
        }
        return result;
    }

    private static Component slice(Span span, int start, int end) {
        return start == 0 && end == span.text().length()
            ? span.component() : Component.literal(span.text().substring(start, end)).setStyle(span.style());
    }

    private static void collect(Component component, Style inherited, List<Span> spans) {
        Style style = component.getStyle().applyTo(inherited);
        if (component.getContents() instanceof PlainTextContents literal) {
            if (!literal.text().isEmpty() || component.getSiblings().isEmpty() && style.getHoverEvent() != null) {
                spans.add(new Span(component.plainCopy().setStyle(style), literal.text()));
            }
        } else {
            spans.add(new Span(component.plainCopy().setStyle(style), null));
        }
        for (Component sibling : component.getSiblings()) {
            collect(sibling, style, spans);
        }
    }

    private static String sender(Style style) {
        if (!(style.getClickEvent() instanceof ClickEvent.OpenUrl link)
            || !link.uri().toString().equals("https://p-l.cc/look") || style.getInsertion() == null) {
            return null;
        }
        var match = TELL.matcher(style.getInsertion());
        return match.matches() ? match.group(1) : null;
    }

    private static boolean hasStandardPaint(Style style) {
        return style.getHoverEvent() instanceof HoverEvent.ShowText hover
            && hover.value().getString().startsWith("Стандартная покраска");
    }

    private static boolean plainStyle(Style style) {
        return FontDescription.DEFAULT.equals(style.getFont()) && style.getHoverEvent() == null
            && style.getClickEvent() == null && style.getInsertion() == null;
    }

    private static void addFiguraBadges(List<Component> badges, Span span) {
        span.text().codePoints().filter(code -> !Character.isWhitespace(code))
            .forEach(code -> badges.add(Component.literal(Character.toString(code)).setStyle(span.style())));
    }
}
