package local.pepelandchat;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import java.util.Arrays;
import java.util.Locale;
import java.util.function.Function;
import java.util.regex.Pattern;

final class MentionText {
    static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final Pattern WORD = Pattern.compile(
        "(?<![\\p{L}\\p{N}_@./:-])(@?)([A-Za-z0-9_]{1,16})(?![\\p{L}\\p{N}_@/]|\\.[\\p{L}\\p{N}])");

    record Token(int start, int end, String prefix) {}

    static Token tokenAt(String text, int cursor) {
        if (text.startsWith("/") || cursor < 1 || cursor > text.length()) {
            return null;
        }
        int at = text.lastIndexOf('@', cursor - 1);
        if (at < 0 || at > 0 && (Character.isLetterOrDigit(text.codePointBefore(at)) || "_@./:".indexOf(text.charAt(at - 1)) >= 0)) {
            return null;
        }
        String prefix = text.substring(at + 1, cursor);
        if (!prefix.isEmpty() && !USERNAME.matcher(prefix).matches()) {
            return null;
        }
        int end = cursor;
        while (end < text.length() && isNameCharacter(text.charAt(end))) {
            end++;
        }
        return end - at - 1 <= 16 ? new Token(at + 1, end, prefix) : null;
    }

    static boolean matches(String name, String prefix) {
        return name != null && USERNAME.matcher(name).matches()
            && name.toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT));
    }

    private static boolean isNameCharacter(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_';
    }

    static int[] colors(String text, Function<String, int[]> playerColors) {
        var matches = WORD.matcher(text);
        int[] colors = null;
        while (matches.find()) {
            int[] palette = playerColors.apply(matches.group(2));
            if (palette == null || palette.length != matches.group(2).length()) {
                continue;
            }
            if (colors == null) {
                colors = new int[text.length()];
                Arrays.fill(colors, -1);
            }
            System.arraycopy(palette, 0, colors, matches.start(2), palette.length);
            if (matches.start() < matches.start(2)) {
                colors[matches.start()] = palette[0];
            }
        }
        return colors;
    }

    static MutableComponent coloredText(String text, Style base, int[] colors) {
        if (colors == null) {
            return Component.literal(text).setStyle(base);
        }
        var output = Component.empty();
        int start = 0;
        while (start < text.length()) {
            int end = start + 1;
            while (end < text.length() && colors[end] == colors[start]) {
                end++;
            }
            output.append(Component.literal(text.substring(start, end))
                .setStyle(colors[start] < 0 ? base : base.withColor(colors[start])));
            start = end;
        }
        return output;
    }

    static FormattedCharSequence inputFormat(String full, String slice, int offset, Function<String, int[]> playerColors) {
        if (full.startsWith("/") || offset < 0 || offset + slice.length() > full.length()) {
            return null;
        }
        int[] colors = colors(full, playerColors);
        if (colors == null) {
            return null;
        }
        return coloredText(slice, Style.EMPTY, Arrays.copyOfRange(colors, offset, offset + slice.length())).getVisualOrderText();
    }

    private MentionText() {}
}
