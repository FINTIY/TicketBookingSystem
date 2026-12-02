import java.util.*;

/** Small string helpers: URL slugs, JSON escaping, XML escaping. */
public final class Util {
    public static String slug(String s) {
        return s.toLowerCase().replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
    }

    public static String esc(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ");
    }

    public static String xml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    public static String quotedList(Collection<String> items) {
        StringJoiner j = new StringJoiner(",");
        for (String s : items) j.add("\"" + esc(s) + "\"");
        return j.toString();
    }
}
