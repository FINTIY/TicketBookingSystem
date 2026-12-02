import java.util.List;

/** A movie in the catalogue. */
public record Movie(String id, String title, String genre, int minutes, String origin,
                    String c1, String c2, List<String> languages) {
    /** URL slug. Ids are already URL-safe, so the id doubles as the slug. */
    public String slug() { return id; }
}
