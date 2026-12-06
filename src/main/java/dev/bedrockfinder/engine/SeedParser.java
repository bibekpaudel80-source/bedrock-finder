package dev.bedrockfinder.engine;

/** Parses the seed text field the same way vanilla's world-creation screen does. */
public final class SeedParser {
    public record Result(boolean valid, long seed, String message) {}

    private SeedParser() {}

    public static Result parse(String text) {
        if (text == null || text.isBlank())
            return new Result(false, 0, "Enter the world seed.");
        String t = text.trim();
        if (t.matches("[+-]?\\d+")) {
            try {
                return new Result(true, Long.parseLong(t.startsWith("+") ? t.substring(1) : t), "");
            } catch (NumberFormatException e) {
                return new Result(false, 0, "Seed is outside the 64-bit range (-9223372036854775808 .. 9223372036854775807).");
            }
        }
        // Vanilla: a non-numeric seed string is turned into a seed via String.hashCode().
        return new Result(true, t.hashCode(), "Text seed: using vanilla hash " + t.hashCode());
    }
}
