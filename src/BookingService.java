import java.util.*;

/**
 * Catalogue and booking engine.
 *
 * DSA:
 *  - TreeMap: cities sorted alphabetically.
 *  - HashMap: O(1) lookup of movies, theatres, shows, tickets by id/slug.
 *  - MovieTrie: prefix search over titles.
 *  - Stack (ArrayDeque): undo of the latest booking.
 *  - Heap-based hold expiry (inside Show).
 */
public class BookingService {
    public record Theatre(String id, String name, String city) {}

    public record Ticket(String id, String showId, String customer, String phone, String email,
                         List<String> seats, List<int[]> cells, int total, long bookedAt) {}

    public static final long HOLD_MILLIS = 3 * 60 * 1000L;

    private final TreeMap<String, List<Theatre>> cityTheatres = new TreeMap<>();
    private final Map<String, Theatre> theatres = new HashMap<>();
    private final Map<String, Movie> movies = new HashMap<>();
    private final Map<String, Movie> movieBySlug = new HashMap<>();
    private final Map<String, Show> shows = new HashMap<>();
    private final Map<String, Ticket> tickets = new HashMap<>();
    private final Deque<String> undo = new ArrayDeque<>();
    private final MovieTrie trie = new MovieTrie();
    private int holdNo = 1, ticketNo = 1000;

    // ---------- catalogue ----------

    public synchronized void addMovie(Movie m) {
        movies.put(m.id(), m);
        movieBySlug.put(m.slug(), m);
        trie.insert(m.title(), m.id());
    }

    public synchronized void addTheatre(Theatre t) {
        theatres.put(t.id(), t);
        cityTheatres.computeIfAbsent(t.city(), k -> new ArrayList<>()).add(t);
    }

    public synchronized void addShow(Show s) { shows.put(s.id, s); }

    public synchronized List<String> cities() { return new ArrayList<>(cityTheatres.keySet()); }

    public synchronized Movie movieBySlug(String slug) { return movieBySlug.get(slug); }

    public synchronized Movie movieById(String id) { return movies.get(id); }

    public synchronized Theatre theatre(String id) { return theatres.get(id); }

    public synchronized Show show(String id) { return shows.get(id); }

    public synchronized Ticket ticket(String id) { return tickets.get(id); }

    /** Movies that have at least one show in this city. Optional title-prefix filter via the Trie. */
    public synchronized List<Movie> moviesInCity(String city, String prefix) {
        Set<String> ids = new HashSet<>();
        Set<String> theatreIds = new HashSet<>();
        for (Theatre t : cityTheatres.getOrDefault(city, List.of())) theatreIds.add(t.id());
        for (Show s : shows.values()) if (theatreIds.contains(s.theatreId)) ids.add(s.movieId);
        if (prefix != null && !prefix.isBlank()) ids.retainAll(new HashSet<>(trie.search(prefix)));
        List<Movie> out = new ArrayList<>();
        for (String id : ids) out.add(movies.get(id));
        out.sort(Comparator.comparing(Movie::title));
        return out;
    }

    /** Shows of one movie in one city on one date, grouped by theatre, sorted by time. */
    public synchronized Map<Theatre, List<Show>> showsFor(String city, String movieId, String date) {
        Map<Theatre, List<Show>> out = new LinkedHashMap<>();
        for (Theatre t : cityTheatres.getOrDefault(city, List.of())) {
            List<Show> list = new ArrayList<>();
            for (Show s : shows.values())
                if (s.theatreId.equals(t.id()) && s.movieId.equals(movieId) && s.date.equals(date)) list.add(s);
            if (!list.isEmpty()) {
                list.sort(Comparator.comparing(s -> s.time));
                out.put(t, list);
            }
        }
        return out;
    }

    // ---------- seats ----------

    /** Auto-picks the best seats (BFS from centre) and holds them. Null if not enough seats. */
    public synchronized Show.Hold autoHold(String showId, int count) {
        Show s = requireShow(showId);
        validateCount(count);
        long now = System.currentTimeMillis();
        s.releaseExpired(now);
        List<int[]> cells = s.findBestSeats(count);
        if (cells.size() < count) return null;
        return s.holdCells("H" + holdNo++, cells, now, HOLD_MILLIS);
    }

    /** Holds the seats the user picked by hand (labels like "C5"). Null if any is taken or invalid. */
    public synchronized Show.Hold manualHold(String showId, List<String> labels) {
        Show s = requireShow(showId);
        if (labels.isEmpty() || labels.size() > 10) throw new IllegalArgumentException("Pick 1 to 10 seats");
        long now = System.currentTimeMillis();
        s.releaseExpired(now);
        List<int[]> cells = new ArrayList<>();
        for (String l : labels) {
            int[] c = s.parse(l);
            if (c == null) throw new IllegalArgumentException("Invalid seat " + l);
            cells.add(c);
        }
        return s.holdCells("H" + holdNo++, cells, now, HOLD_MILLIS);
    }

    public synchronized void releaseHold(String showId, String holdId) {
        Show s = requireShow(showId);
        s.releaseExpired(System.currentTimeMillis());
        s.dropHold(holdId); // no-op if the hold already expired or was confirmed
    }

    // ---------- booking ----------

    /** Turns a live hold into a ticket. Throws if the hold has expired. */
    public synchronized Ticket confirm(String showId, String holdId, String name, String phone, String email) {
        Show s = requireShow(showId);
        s.releaseExpired(System.currentTimeMillis());
        Show.Hold h = s.confirm(holdId);
        if (h == null) throw new IllegalStateException("Your seat hold expired. Please select seats again.");
        List<int[]> cells = new ArrayList<>(h.seats());
        cells.sort(Comparator.<int[]>comparingInt(c -> c[0]).thenComparingInt(c -> c[1]));
        List<String> labels = new ArrayList<>();
        for (int[] c : cells) labels.add(Show.label(c[0], c[1]));
        Ticket t = new Ticket("TKT" + (ticketNo++), showId, name, phone, email, labels, cells,
                              Show.priceFor(cells), System.currentTimeMillis());
        tickets.put(t.id(), t);
        undo.push(t.id());
        return t;
    }

    public synchronized boolean cancel(String ticketId) {
        Ticket t = tickets.remove(ticketId);
        if (t == null) return false;
        undo.remove(ticketId);
        shows.get(t.showId()).release(t.cells());
        return true;
    }

    public synchronized Ticket undoLast() {
        String last = undo.peek();
        if (last == null) return null;
        Ticket t = tickets.get(last);
        cancel(last);
        return t;
    }

    public synchronized List<Ticket> allTickets() {
        List<Ticket> l = new ArrayList<>(tickets.values());
        l.sort(Comparator.comparing(Ticket::id));
        return l;
    }

    // ---------- helpers ----------

    private Show requireShow(String id) {
        Show s = shows.get(id);
        if (s == null) throw new IllegalArgumentException("Unknown show " + id);
        return s;
    }

    private static void validateCount(int c) {
        if (c < 1 || c > 10) throw new IllegalArgumentException("Pick 1 to 10 seats");
    }
}
