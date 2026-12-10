package local.pepelandchat;

public final class InputRouter {
    public enum Action { PASS, CHAT, COMMAND, EMPTY }
    public record Route(Action action, String payload) {}

    private InputRouter() {}

    public static Route route(String normalized, boolean enabled) {
        if (!enabled || !normalized.startsWith("!")) {
            return new Route(Action.PASS, normalized);
        }
        if (normalized.startsWith("!!")) {
            return new Route(Action.CHAT, normalized.substring(1));
        }
        String message = normalized.substring(1).stripLeading();
        return message.isBlank() ? new Route(Action.EMPTY, "") : new Route(Action.COMMAND, "g " + message);
    }
}
