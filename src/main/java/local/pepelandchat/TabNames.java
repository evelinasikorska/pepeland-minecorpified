package local.pepelandchat;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.PlainTextContents;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

final class TabNames {
    private static final Pattern WORD = Pattern.compile("(?<![\\p{L}\\p{N}_])[A-Za-z0-9_]{1,16}(?![\\p{L}\\p{N}_])");
    private record Run(Component component, String text) {}

    static Component format(Component row, String profile, ChatConfig config) {
        boolean placeholder = profile.startsWith("|slot_");
        if (!placeholder && (!MentionText.USERNAME.matcher(profile).matches() || !hasSettings(profile, config))) {
            return row;
        }

        var runs = new ArrayList<Run>();
        var visible = new StringBuilder();
        collect(row, Style.EMPTY, runs, visible);
        var words = WORD.matcher(visible);
        int from = -1;
        int to = -1;
        while (words.find()) {
            if (!placeholder && !profile.equalsIgnoreCase(words.group())) {
                continue;
            }
            if (from >= 0 || placeholder && !hasSettings(words.group(), config)) {
                return row;
            }
            from = words.start();
            to = words.end();
        }
        if (from < 0) {
            return row;
        }
        String username = visible.substring(from, to);
        var prefix = ChatFormatter.rankPrefix(username, config);
        var name = new ChatMessage.Name(new ChatMessage.Identity(username, null), Component.literal(username),
            ChatMessage.PaintStatus.UNKNOWN, true);
        var paint = ChatFormatter.nicknamePaint(name, config);
        if (prefix.getString().isEmpty() && paint == null) {
            return row;
        }
        var result = Component.empty();
        int[] colors = paint == null ? null : ChatFormatter.paintColors(paint, to - from);
        int position = 0;
        for (Run run : runs) {
            int size = run.text() == null ? 1 : run.text().length();
            int end = position + size;
            if (end <= from || position >= to) {
                result.append(run.component());
            } else {
                Style style = run.component().getStyle();
                if (run.text() == null || !ChatFormatter.vanillaTextFont(style)) {
                    return row;
                }
                int start = Math.max(from, position);
                int finish = Math.min(to, end);
                if (position < from) {
                    result.append(Component.literal(run.text().substring(0, from - position)).setStyle(style));
                }
                if (start == from) {
                    result.append(prefix);
                }
                String piece = run.text().substring(start - position, finish - position);
                result.append(MentionText.coloredText(piece, style, colors == null ? null
                    : Arrays.copyOfRange(colors, start - from, finish - from)));
                if (end > to) {
                    result.append(Component.literal(run.text().substring(to - position)).setStyle(style));
                }
            }
            position = end;
        }
        return result;
    }

    private static boolean hasSettings(String name, ChatConfig config) {
        String key = ChatConfig.playerKey(name);
        return config.playerRanks.containsKey(key) || config.playerPaints.containsKey(key);
    }

    private static void collect(Component component, Style parent, List<Run> runs, StringBuilder visible) {
        Style style = component.getStyle().applyTo(parent);
        if (component.getContents() instanceof PlainTextContents literal) {
            if (!literal.text().isEmpty() || component.getSiblings().isEmpty() && !style.isEmpty()) {
                runs.add(new Run(component.plainCopy().setStyle(style), literal.text()));
                visible.append(literal.text());
            }
        } else {
            runs.add(new Run(component.plainCopy().setStyle(style), null));
            visible.append('\uFFFC');
        }
        for (Component child : component.getSiblings()) {
            collect(child, style, runs, visible);
        }
    }

    private TabNames() {}
}
