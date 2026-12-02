import java.time.LocalDate;
import java.util.*;

/** Dummy catalogue: 12 cities, 10 theatres each, 22 movies (Bollywood + Hollywood), showtimes for today + 7 days. */
public final class Seed {
    private static final String[] MOVIES = {
        // slug|title|genre|minutes|origin|colour1|colour2|languages
        "oppenheimer|Oppenheimer|Drama|180|Hollywood|#1b1b1b|#7a5c2e|English,Hindi",
        "interstellar|Interstellar|Sci-Fi|169|Hollywood|#0b1d3a|#1e5a96|English,Hindi",
        "inception|Inception|Thriller|148|Hollywood|#1a1a2e|#7b2d26|English,Hindi",
        "the-dark-knight|The Dark Knight|Action|152|Hollywood|#0a0a0a|#3a3a3a|English,Hindi",
        "dune-part-two|Dune: Part Two|Sci-Fi|166|Hollywood|#5c3a12|#e0a040|English,Hindi",
        "barbie|Barbie|Comedy|114|Hollywood|#e0268f|#ffb6d9|English,Hindi",
        "avatar-way-of-water|Avatar: The Way of Water|Sci-Fi|192|Hollywood|#003f5c|#2ec4b6|English,Hindi",
        "top-gun-maverick|Top Gun: Maverick|Action|131|Hollywood|#1d2b53|#c0c9d6|English,Hindi",
        "spider-man-no-way-home|Spider-Man: No Way Home|Action|148|Hollywood|#8b0000|#1e3a8a|English,Hindi",
        "deadpool-and-wolverine|Deadpool & Wolverine|Action|127|Hollywood|#7f1d1d|#facc15|English,Hindi",
        "3-idiots|3 Idiots|Comedy|170|Bollywood|#3d2b00|#d4a017|Hindi,English",
        "dangal|Dangal|Drama|161|Bollywood|#14532d|#a3e635|Hindi,English",
        "gully-boy|Gully Boy|Drama|153|Bollywood|#1f2937|#9ca3af|Hindi,English",
        "pathaan|Pathaan|Action|146|Bollywood|#7c2d12|#fb923c|Hindi,English",
        "jawan|Jawan|Action|169|Bollywood|#111827|#dc2626|Hindi,English",
        "animal|Animal|Action|201|Bollywood|#422006|#b45309|Hindi,English",
        "stree-2|Stree 2|Horror|147|Bollywood|#1e1b4b|#7c3aed|Hindi,English",
        "kabir-singh|Kabir Singh|Drama|173|Bollywood|#4a044e|#c026d3|Hindi,English",
        "laapataa-ladies|Laapataa Ladies|Comedy|124|Bollywood|#fde68a|#f59e0b|Hindi,English",
        "chhaava|Chhaava|Drama|160|Bollywood|#451a03|#ea580c|Hindi,English",
        "sholay|Sholay|Action|204|Bollywood|#292524|#a8a29e|Hindi,English",
        "dil-chahta-hai|Dil Chahta Hai|Romance|153|Bollywood|#0c4a6e|#38bdf8|Hindi,English",
    };

    static final String[] CITIES = {
        "Bengaluru", "Chennai", "Mumbai", "Delhi", "Hyderabad", "Pune",
        "Kolkata", "Ahmedabad", "Jaipur", "Kochi", "Lucknow", "Chandigarh"
    };

    static final String[] THEATRES = {
        "PVR ICON", "INOX Megaplex", "Cinepolis", "Miraj Cinemas", "PVR Director's Cut",
        "INOX Insignia", "Cinepolis VIP", "MovieMax", "Carnival Cinemas", "Delite Cinemas"
    };

    static final String[] TIMES = {
        "09:00", "10:15", "11:30", "12:45", "14:00", "15:15",
        "16:30", "17:45", "19:00", "20:15", "21:30", "22:45"
    };
    static final int ROWS = 8, COLS = 12, DAYS = 8;
    private static List<String> DATES = List.of();

    public static void load(BookingService svc) {
        List<Movie> movies = new ArrayList<>();
        for (String row : MOVIES) {
            String[] p = row.split("\\|");
            Movie m = new Movie(p[0], p[1], p[2], Integer.parseInt(p[3]), p[4], p[5], p[6],
                                List.of(p[7].split(",")));
            movies.add(m);
            svc.addMovie(m);
        }

        LocalDate today = LocalDate.now();
        DATES = today.datesUntil(today.plusDays(DAYS)).map(LocalDate::toString).toList();

        int theatreNo = 1, showNo = 1;
        for (String city : CITIES) {
            for (int ti = 0; ti < THEATRES.length; ti++) {
                BookingService.Theatre t = new BookingService.Theatre("T" + theatreNo++,
                    THEATRES[ti] + " " + city, city);
                svc.addTheatre(t);

                // Each theatre runs its own 3 slots; every movie gets both languages and both formats.
                String[] times = {TIMES[ti % TIMES.length], TIMES[(ti + 5) % TIMES.length],
                                  TIMES[(ti + 10) % TIMES.length]};
                for (String date : DATES) {
                    for (Movie m : movies) {
                        for (int k = 0; k < times.length; k++) {
                            String lang = m.languages().get((ti + k) % m.languages().size());
                            String fmt = (ti + k) % 2 == 0 ? "3D" : "2D";
                            svc.addShow(new Show("SH" + showNo++, t.id(), m.id(), date, times[k],
                                                 lang, fmt, ROWS, COLS));
                        }
                    }
                }
            }
        }
    }

    public static List<String> cities() { return List.of(CITIES); }

    public static List<String> dates() { return DATES; }

    /** Generated SVG poster for a movie. Used when no real poster file exists in web/posters. */
    public static String posterSvg(Movie m) {
        return "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"300\" height=\"450\" viewBox=\"0 0 300 450\">"
             + "<defs><linearGradient id=\"g\" x1=\"0\" y1=\"0\" x2=\"1\" y2=\"1\">"
             + "<stop offset=\"0\" stop-color=\"" + m.c1() + "\"/><stop offset=\"1\" stop-color=\"" + m.c2() + "\"/>"
             + "</linearGradient></defs>"
             + "<rect width=\"300\" height=\"450\" fill=\"url(#g)\"/>"
             + "<circle cx=\"150\" cy=\"170\" r=\"90\" fill=\"#ffffff22\"/>"
             + "<text x=\"150\" y=\"300\" text-anchor=\"middle\" font-family=\"Arial\" font-size=\"26\" font-weight=\"bold\" fill=\"#fff\">"
             + Util.xml(m.title()) + "</text>"
             + "<text x=\"150\" y=\"335\" text-anchor=\"middle\" font-family=\"Arial\" font-size=\"13\" fill=\"#ffffffcc\">"
             + Util.xml(m.genre().toUpperCase()) + " · " + Util.xml(m.origin().toUpperCase()) + "</text>"
             + "<text x=\"150\" y=\"420\" text-anchor=\"middle\" font-family=\"Arial\" font-size=\"12\" fill=\"#ffffff99\">CINEHUB</text>"
             + "</svg>";
    }
}
