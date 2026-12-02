import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;

/**
 * One screening: a movie in a theatre on a date at a time, in a language and format.
 *
 * DSA:
 *  - 2D boolean grid for seats (O(1) lookup by row and column).
 *  - BFS from the screen centre to auto-pick the best free seats.
 *  - Seat holds: HashMap holdId -> Hold, plus a min-heap (PriorityQueue) by expiry.
 */
public class Show {
    public record Hold(String id, List<int[]> seats, long expiresAt) {}

    public final String id, theatreId, movieId, date, time, language, format;
    public final int rows, cols;
    private final boolean[][] taken;
    private final Map<String, Hold> holds = new HashMap<>();
    private final PriorityQueue<Hold> byExpiry = new PriorityQueue<>(Comparator.comparingLong(Hold::expiresAt));

    public Show(String id, String theatreId, String movieId, String date, String time,
                String language, String format, int rows, int cols) {
        this.id = id; this.theatreId = theatreId; this.movieId = movieId; this.date = date; this.time = time;
        this.language = language; this.format = format; this.rows = rows; this.cols = cols;
        this.taken = new boolean[rows][cols];
    }

    /** Date + time this screening starts, used to hide already-started shows. */
    public LocalDateTime startsAt() { return LocalDate.parse(date).atTime(LocalTime.parse(time)); }

    public static String label(int r, int c) { return "" + (char) ('A' + r) + (c + 1); }

    /** "C5" -> {2, 4}. Returns null if malformed or outside this grid. */
    public int[] parse(String label) {
        if (label == null || label.length() < 2) return null;
        int r = Character.toUpperCase(label.charAt(0)) - 'A';
        int c;
        try { c = Integer.parseInt(label.substring(1)) - 1; }
        catch (NumberFormatException e) { return null; }
        return (r < 0 || r >= rows || c < 0 || c >= cols) ? null : new int[]{r, c};
    }

    /** Price tier by row: A-B Recliner, C-E Premium, F onward Classic. */
    public static String tierName(int r) { return r < 2 ? "Recliner" : r < 5 ? "Premium" : "Classic"; }
    public static int tierPrice(int r) { return r < 2 ? 350 : r < 5 ? 250 : 180; }

    public static int priceFor(List<int[]> cells) {
        int total = 0;
        for (int[] c : cells) total += tierPrice(c[0]);
        return total;
    }

    /** Frees seats whose hold has expired. Called before every read or write. */
    public synchronized void releaseExpired(long now) {
        while (!byExpiry.isEmpty() && byExpiry.peek().expiresAt() <= now) {
            Hold h = byExpiry.poll();
            if (holds.remove(h.id()) != null) free(h.seats());
        }
    }

    private void free(List<int[]> cells) { for (int[] c : cells) taken[c[0]][c[1]] = false; }
    private void mark(List<int[]> cells) { for (int[] c : cells) taken[c[0]][c[1]] = true; }

    public synchronized int freeCount() {
        int n = 0;
        for (boolean[] row : taken) for (boolean b : row) if (!b) n++;
        return n;
    }

    public synchronized List<String> takenLabels() {
        List<String> out = new ArrayList<>();
        for (int r = 0; r < rows; r++)
            for (int c = 0; c < cols; c++)
                if (taken[r][c]) out.add(label(r, c));
        return out;
    }

    /** BFS outward from the centre; returns up to count free cells (possibly fewer). */
    public synchronized List<int[]> findBestSeats(int count) {
        List<int[]> out = new ArrayList<>();
        boolean[][] seen = new boolean[rows][cols];
        Deque<int[]> q = new ArrayDeque<>();
        int sr = rows / 2, sc = cols / 2;
        q.add(new int[]{sr, sc});
        seen[sr][sc] = true;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!q.isEmpty() && out.size() < count) {
            int[] cur = q.poll();
            if (!taken[cur[0]][cur[1]]) out.add(cur);
            for (int[] d : dirs) {
                int nr = cur[0] + d[0], nc = cur[1] + d[1];
                if (nr >= 0 && nr < rows && nc >= 0 && nc < cols && !seen[nr][nc]) {
                    seen[nr][nc] = true;
                    q.add(new int[]{nr, nc});
                }
            }
        }
        return out;
    }

    /** Holds the given cells for millis. Returns null if any cell is already taken. */
    public synchronized Hold holdCells(String holdId, List<int[]> cells, long now, long millis) {
        for (int[] c : cells) if (taken[c[0]][c[1]]) return null;
        mark(cells);
        Hold h = new Hold(holdId, List.copyOf(cells), now + millis);
        holds.put(holdId, h);
        byExpiry.add(h);
        return h;
    }

    public synchronized boolean holdLive(String holdId) { return holds.containsKey(holdId); }

    /** Cancels one specific live hold and frees its seats. Other holds are untouched. */
    public synchronized void dropHold(String holdId) {
        Show.Hold h = holds.remove(holdId);
        if (h != null) free(h.seats());
    }

    /** Turns a live hold into a booking. Seats stay taken. Returns null if the hold is gone. */
    public synchronized Hold confirm(String holdId) { return holds.remove(holdId); }

    /** Frees seats of a cancelled booking. */
    public synchronized void release(List<int[]> cells) { free(cells); }
}
