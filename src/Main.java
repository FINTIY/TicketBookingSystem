import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * JDK-only HTTP server on http://localhost:8080.
 *  - Any page URL (/, /mumbai, /mumbai/animal, /mumbai/animal/TKT1000) returns web/index.html;
 *    the browser router decides what to show.
 *  - /api/* is JSON. /api/ticket/<id>.pdf is the PDF download.
 *  - Real poster files in web/posters/ are served if present; otherwise a generated SVG is used.
 */
public class Main {
    static final BookingService svc = new BookingService();

    public static void main(String[] args) throws IOException {
        Seed.load(svc);
        HttpServer server = HttpServer.create(new InetSocketAddress(8080), 0);
        server.createContext("/api/", Main::api);
        server.createContext("/posters/", Main::poster);
        server.createContext("/", Main::app);
        server.start();
        System.out.println("CineHub running at http://localhost:8080");
    }

    // ---------- static / app shell ----------

    static void app(HttpExchange ex) throws IOException {
        String p = ex.getRequestURI().getPath();
        if (p.contains("..")) { send(ex, 404, "text/plain", "Not found"); return; }
        Path file = Path.of("web", p.equals("/") || !p.contains(".") ? "index.html" : p.substring(1));
        if (!Files.isRegularFile(file)) file = Path.of("web", "index.html");
        send(ex, 200, typeOf(file.getFileName().toString()), Files.readAllBytes(file));
    }

    static void poster(HttpExchange ex) throws IOException {
        ex.getResponseHeaders().set("Cache-Control", "no-cache");
        String name = ex.getRequestURI().getPath().substring("/posters/".length());
        if (name.contains("..") || name.contains("/")) { send(ex, 404, "text/plain", "Not found"); return; }
        String id = name.replaceAll("\\.(jpg|jpeg|png|svg)$", "");
        // Serve the first real upload for this movie, whatever its extension.
        for (String ext : new String[]{"jpg", "jpeg", "png", "svg"}) {
            Path file = Path.of("web", "posters", id + "." + ext);
            if (Files.isRegularFile(file)) { send(ex, 200, typeOf(file.getFileName().toString()), Files.readAllBytes(file)); return; }
        }
        Movie m = svc.movieBySlug(id);
        if (m == null) { send(ex, 404, "text/plain", "Not found"); return; }
        send(ex, 200, "image/svg+xml", Seed.posterSvg(m));
    }

    static String typeOf(String n) {
        if (n.endsWith(".html")) return "text/html; charset=utf-8";
        if (n.endsWith(".svg")) return "image/svg+xml";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".pdf")) return "application/pdf";
        return "application/octet-stream";
    }

    // ---------- API ----------

    static void api(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        if ("OPTIONS".equals(ex.getRequestMethod())) {
            ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
            ex.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
            ex.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
            ex.sendResponseHeaders(204, -1);
            ex.getResponseBody().close();
            return;
        }
        Map<String, String> q = query(ex);
        try {
            switch (path) {
                case "/api/cities" -> json(ex, 200, "[" + Util.quotedList(svc.cities()) + "]");
                case "/api/dates" -> json(ex, 200, "[" + Util.quotedList(Seed.dates()) + "]");
                case "/api/movies" -> json(ex, 200, moviesJson(q.getOrDefault("city", ""), q.get("q")));
                case "/api/city-shows" -> json(ex, 200, theatresJson(q.getOrDefault("city", ""),
                        q.getOrDefault("movie", ""), q.getOrDefault("date", "")));
                case "/api/seats" -> json(ex, 200, seatsJson(q.getOrDefault("show", "")));
                case "/api/hold" -> hold(ex);
                case "/api/release" -> release(ex);
                case "/api/confirm" -> confirm(ex);
                case "/api/cancel" -> cancel(ex);
                case "/api/ticket" -> json(ex, 200, ticketJson(need(svc.ticket(q.getOrDefault("id", "")), "Ticket not found")));
                case "/api/undo" -> undo(ex);
                case "/api/bookings" -> {
                    StringJoiner j = new StringJoiner(",", "[", "]");
                    for (var t : svc.allTickets()) j.add(ticketJson(t));
                    json(ex, 200, j.toString());
                }
                default -> {
                    if (path.startsWith("/api/ticket/") && path.endsWith(".pdf")) pdf(ex, path);
                    else json(ex, 404, "{\"error\":\"Not found\"}");
                }
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            json(ex, 400, "{\"error\":\"" + Util.esc(e.getMessage()) + "\"}");
        }
    }

    static String moviesJson(String city, String prefix) {
        StringJoiner j = new StringJoiner(",", "[", "]");
        for (Movie m : svc.moviesInCity(city, prefix)) {
            j.add("{\"id\":\"" + m.id() + "\",\"slug\":\"" + m.slug() + "\",\"title\":\"" + Util.esc(m.title())
                + "\",\"genre\":\"" + m.genre() + "\",\"origin\":\"" + m.origin() + "\",\"minutes\":" + m.minutes()
                + ",\"languages\":[" + Util.quotedList(m.languages()) + "]}");
        }
        return j.toString();
    }

    /** Theatres with shows for one movie in one city on one date, hiding shows that already started. */
    static String theatresJson(String city, String movieId, String date) {
        if (date == null || date.isBlank()) date = Seed.dates().get(0);
        StringJoiner j = new StringJoiner(",", "[", "]");
        LocalDateTime now = LocalDateTime.now();
        for (var e : svc.showsFor(city, movieId, date).entrySet()) {
            StringJoiner shows = new StringJoiner(",", "[", "]");
            int count = 0;
            for (Show s : e.getValue()) {
                if (!s.startsAt().isAfter(now)) continue;
                shows.add("{\"id\":\"" + s.id + "\",\"time\":\"" + s.time + "\",\"language\":\"" + s.language
                    + "\",\"format\":\"" + s.format + "\",\"free\":" + s.freeCount() + "}");
                count++;
            }
            if (count > 0) j.add("{\"theatreId\":\"" + e.getKey().id() + "\",\"theatre\":\"" + Util.esc(e.getKey().name())
                + "\",\"shows\":" + shows + "}");
        }
        return j.toString();
    }

    static String seatsJson(String showId) {
        Show s = need(svc.show(showId), "Unknown show");
        StringJoiner tiers = new StringJoiner(",", "[", "]");
        for (int r = 0; r < s.rows; r++)
            tiers.add("{\"row\":\"" + (char) ('A' + r) + "\",\"tier\":\"" + Show.tierName(r)
                + "\",\"price\":" + Show.tierPrice(r) + "}");
        return "{\"rows\":" + s.rows + ",\"cols\":" + s.cols + ",\"date\":\"" + s.date + "\",\"language\":\"" + s.language
             + "\",\"format\":\"" + s.format + "\",\"tiers\":" + tiers
             + ",\"taken\":[" + Util.quotedList(s.takenLabels()) + "]}";
    }

    static void hold(HttpExchange ex) throws IOException {
        requirePost(ex);
        String body = body(ex);
        String showId = field(body, "showId");
        String seatsRaw = field(body, "seats");
        Show.Hold h;
        if (seatsRaw.contains(",") || seatsRaw.matches("[A-Za-z][0-9]+")) {
            // manual selection: comma-separated labels like "C5,C6"
            h = svc.manualHold(showId, Arrays.asList(seatsRaw.split(",")));
            if (h == null) { json(ex, 409, "{\"error\":\"Those seats were just taken. Please choose again.\"}"); return; }
        } else {
            h = svc.autoHold(showId, Integer.parseInt(seatsRaw));
            if (h == null) { json(ex, 409, "{\"error\":\"Not enough free seats\"}"); return; }
        }
        StringJoiner labels = new StringJoiner(",", "[", "]");
        for (int[] c : h.seats()) labels.add("\"" + Show.label(c[0], c[1]) + "\"");
        json(ex, 200, "{\"holdId\":\"" + h.id() + "\",\"holdSeconds\":" + BookingService.HOLD_MILLIS / 1000
             + ",\"seatLabels\":" + labels + ",\"total\":" + Show.priceFor(h.seats()) + "}");
    }

    static void release(HttpExchange ex) throws IOException {
        requirePost(ex);
        String body = body(ex);
        svc.releaseHold(field(body, "showId"), field(body, "holdId"));
        json(ex, 200, "{\"released\":true}");
    }

    static void confirm(HttpExchange ex) throws IOException {
        requirePost(ex);
        String body = body(ex);
        String name = field(body, "name").trim();
        String phone = field(body, "phone").trim();
        String email = field(body, "email").trim();
        if (name.isEmpty()) throw new IllegalArgumentException("Name is required");
        if (!phone.matches("\\d{10}")) throw new IllegalArgumentException("Phone must be 10 digits");
        if (!email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) throw new IllegalArgumentException("Enter a valid email");
        BookingService.Ticket t = svc.confirm(field(body, "showId"), field(body, "holdId"), name, phone, email);
        json(ex, 200, ticketJson(t));
    }

    static void cancel(HttpExchange ex) throws IOException {
        requirePost(ex);
        String id = field(body(ex), "ticketId");
        if (!svc.cancel(id)) { json(ex, 404, "{\"error\":\"Ticket not found\"}"); return; }
        json(ex, 200, "{\"cancelled\":\"" + id + "\"}");
    }

    static void undo(HttpExchange ex) throws IOException {
        requirePost(ex);
        var t = svc.undoLast();
        if (t == null) json(ex, 404, "{\"error\":\"Nothing to undo\"}");
        else json(ex, 200, "{\"undone\":\"" + t.id() + "\"}");
    }

    static void pdf(HttpExchange ex, String path) throws IOException {
        String id = path.substring("/api/ticket/".length(), path.length() - ".pdf".length());
        var t = need(svc.ticket(id), "Ticket not found");
        Show s = svc.show(t.showId());
        Movie m = svc.movieById(s.movieId);
        BookingService.Theatre th = svc.theatre(s.theatreId);
        List<String> lines = List.of(
            "CINEHUB TICKET",
            "Movie: " + m.title() + " (" + s.format + ", " + s.language + ")",
            "Theatre: " + th.name() + ", " + th.city(),
            "Show: " + s.date + " " + s.time,
            "Customer: " + t.customer(),
            "Phone: " + t.phone(),
            "Email: " + t.email(),
            "Seats: " + String.join(", ", t.seats()),
            "Total paid: Rs " + t.total(),
            "Ticket ID: " + t.id());
        byte[] bytes = Pdf.ticket(lines);
        ex.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"" + t.id() + ".pdf\"");
        send(ex, 200, "application/pdf", bytes);
    }

    static String ticketJson(BookingService.Ticket t) {
        Show s = svc.show(t.showId());
        Movie m = svc.movieById(s.movieId);
        BookingService.Theatre th = svc.theatre(s.theatreId);
        return "{\"id\":\"" + t.id() + "\",\"customer\":\"" + Util.esc(t.customer()) + "\",\"phone\":\"" + t.phone()
             + "\",\"email\":\"" + Util.esc(t.email()) + "\",\"seats\":[" + Util.quotedList(t.seats())
             + "],\"total\":" + t.total() + ",\"movie\":\"" + Util.esc(m.title()) + "\",\"movieSlug\":\"" + m.slug()
             + "\",\"city\":\"" + Util.esc(th.city()) + "\",\"theatre\":\"" + Util.esc(th.name())
             + "\",\"date\":\"" + s.date + "\",\"time\":\"" + s.time + "\",\"language\":\"" + s.language + "\",\"format\":\"" + s.format + "\"}";
    }

    // ---------- helpers ----------

    static <T> T need(T v, String msg) {
        if (v == null) throw new IllegalArgumentException(msg);
        return v;
    }

    static void requirePost(HttpExchange ex) throws IOException {
        if (!"POST".equals(ex.getRequestMethod())) throw new IllegalArgumentException("POST only");
    }

    static void json(HttpExchange ex, int code, String body) throws IOException {
        send(ex, code, "application/json", body);
    }

    static Map<String, String> query(HttpExchange ex) {
        Map<String, String> out = new HashMap<>();
        String raw = ex.getRequestURI().getRawQuery();
        if (raw == null) return out;
        for (String part : raw.split("&")) {
            String[] kv = part.split("=", 2);
            out.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8),
                    kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "");
        }
        return out;
    }

    static String body(HttpExchange ex) throws IOException {
        return new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    }

    static String field(String json, String key) {
        // Quoted strings may contain commas (e.g. "A1,A2"), so match up to the closing quote.
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*(?:\"([^\"]*)\"|([^\",}\\s]+))").matcher(json);
        if (m.find()) return m.group(1) != null ? m.group(1) : m.group(2);
        m = Pattern.compile("\"" + key + "\"\\s*:\\s*\"?([^\",}]*)\"?").matcher(json);
        if (!m.find()) throw new IllegalArgumentException("Missing field: " + key);
        return m.group(1);
    }

    static void send(HttpExchange ex, int code, String type, String body) throws IOException {
        send(ex, code, type, body.getBytes(StandardCharsets.UTF_8));
    }

    static void send(HttpExchange ex, int code, String type, byte[] body) throws IOException {
        ex.getResponseHeaders().set("Content-Type", type);
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*"); // let Vercel frontend call this API
        ex.sendResponseHeaders(code, body.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(body); }
    }
}
