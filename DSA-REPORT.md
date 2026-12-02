# CineHub — Data Structures & Algorithms Report

CineHub is a movie-ticket booking web app built with plain Java (JDK `HttpServer`, no framework) and a single-page HTML/JavaScript front end. All catalogue and booking data is held in memory; there is no database. This report maps every data structure and algorithm in the code to its exact location, explains how it works, and gives its time complexity.

**Scale of the seeded data**

| Item | Count |
|---|---|
| Cities | 12 |
| Theatres per city | 10 (120 total) |
| Movies | 22 (Bollywood + Hollywood) |
| Dates | 8 (today + 7 days) |
| Show slots per theatre per date | 3 |
| Shows generated | 12 x 10 x 8 x 22 x 3 = **63,360** |
| Seats per show | 8 rows x 12 columns = **96** |

Complexity symbols used below: `C` cities, `T` theatres per city, `D` dates, `M` movies, `K` slots per theatre, `S` total shows (63,360), `R x Cc` seat grid (8 x 12), `H` live holds, `B` bookings, `L` search-prefix length, `k` seats in one booking (max 10).

---

## 1. At a glance

| # | Concept | Java construct | Location | Role |
|---|---|---|---|---|
| 1 | 2-D array | `boolean[][]` | `Show.taken` | seat occupancy, O(1) per seat |
| 2 | Hash map | `HashMap` | `BookingService`, `Show.holds` | O(1) average lookup by id |
| 3 | Hash set | `HashSet` | `moviesInCity`, front end | de-duplication, membership |
| 4 | Balanced search tree | `TreeMap` | `BookingService.cityTheatres`, trie children | cities kept sorted |
| 5 | Trie (prefix tree) | custom `MovieTrie` | `src/MovieTrie.java` | movie-title prefix search |
| 6 | BFS on a grid graph | `ArrayDeque` + `seen[][]` | `Show.findBestSeats` | pick free seats near the centre |
| 7 | Min-heap | `PriorityQueue` | `Show.byExpiry` | expire the earliest seat hold first |
| 8 | Stack (LIFO) | `ArrayDeque` | `BookingService.undo` | undo the latest booking |
| 9 | Queue (FIFO) | `ArrayDeque` | `Show.findBestSeats` | BFS frontier |
| 10 | Sorting + comparators | `List.sort`, `Comparator` | bookings, shows, movies, seats | ordered output |
| 11 | Grouping with insertion order | `LinkedHashMap` | `BookingService.showsFor` | shows grouped by theatre |
| 12 | Greedy selection | BFS order | `Show.findBestSeats` | take the nearest free seat first |
| 13 | Linear search | loops, `String.includes` | city/theatre filters | small lists (<= 22, <= 10) |
| 14 | Modular arithmetic | `%` | carousel, staggered show slots | wrap-around indexing |
| 15 | Regex / tokenisation | `Pattern`, `split` | JSON fields, phone, email, slug | parsing and validation |
| 16 | Offset table | `ArrayList<Integer>` | `Pdf.ticket` | PDF cross-reference table |
| 17 | Debounce | `setTimeout` + `clearTimeout` | movie search box | avoid a request per keypress |

Not used: binary search, DFS, Dijkstra or weighted shortest paths, dynamic programming, recursion, backtracking. The problems here do not need them, and Section 10 explains why.

---

## 2. Hash-based lookup — `HashMap` / `HashSet`

**Where**

- `src/BookingService.java:22-26` keeps five maps: `theatres` (id -> theatre), `movies` (id -> movie), `movieBySlug` (slug -> movie), `shows` (id -> show), `tickets` (id -> ticket).
- `src/Show.java:20` keeps `holds` (hold id -> hold).
- `src/Show.java:66-78` counts and lists taken seats.
- `src/BookingService.java:60-63` uses two `HashSet`s to de-duplicate movie ids and theatre ids while building the city catalogue.
- Front end `web/index.html:405` builds `new Set(data.taken)` for O(1) "is this seat sold?" checks, and `:393`/`:447` uses a `Set` for the user's current selection.

**How it works**

A hash function turns the key (ticket id like `TKT1000`, show id, theatre id) into a bucket index. Java's `HashMap` resolves collisions with a linked list, and treeifies a bucket to a red-black tree when it grows beyond eight entries, so the worst case is O(log n) rather than O(n).

**Complexity**

| Operation | Average | Worst |
|---|---|---|
| get / put / contains | O(1) | O(log n) with treeified bucket |
| remove | O(1) | O(log n) |

**Why it is used**

Every page request resolves ids (`showId`, `ticketId`, movie slug). Scanning the 63,360-element show list for each lookup would be far too slow; the maps turn these into constant-time operations.

---

## 3. Sorted keys — `TreeMap`

**Where:** `src/BookingService.java:21` (`cityTheatres`), `:46` (`cities()` returns the key set in order), and `src/MovieTrie.java:10` (children keyed by character in a `TreeMap`).

**How it works:** a red-black tree keeps keys in sorted order. Adding a city is O(log C); iterating the key set is O(C) and yields cities alphabetically (Ahmedabad, Bengaluru, Chandigarh, ...). The app therefore needs no separate sort for the city list.

`addTheatre` also uses `computeIfAbsent(city, k -> new ArrayList<>())` (`BookingService.java:41`) to group theatres by city in one pass.

**Complexity:** insert O(log C), lookup O(log C), ordered traversal O(C). With 12 cities this is effectively constant, but the structure keeps the code correct as the catalogue grows.

---

## 4. Trie (prefix tree) — movie search

**Where:** `src/MovieTrie.java` (whole file), inserted from `BookingService.addMovie` (`:36`), queried in `moviesInCity` (`:64`), exposed by `GET /api/movies?city=...&q=...` (`Main.java:79`), typed into the search box at `web/index.html:264-269`.

**Structure**

```java
class Node {
    Map<Character, Node> children = new TreeMap<>();
    List<String> movieIds = new ArrayList<>();   // every movie below this prefix
}
```

Each node represents one prefix. Every node on the path stores the movie id, so once the walk reaches the prefix, the answer is already collected.

**Insert** (`MovieTrie.java:16-22`): lower-case the title, walk character by character, create missing nodes with `computeIfAbsent`, and add the movie id to every node visited. Cost O(L).

**Search** (`MovieTrie.java:25-32`): walk the prefix; if a child is missing, return an empty list; otherwise copy the collected ids through a `LinkedHashSet` (O(K)) to remove duplicates while preserving order.

**Complexity:** O(L + K), independent of the number of movies. A linear scan would be O(M x L).

**Search behaviour and limitation:** this is a *prefix* trie, so `"opp"` finds Oppenheimer, but `"dark"` does **not** find "The Dark Knight" because its title starts with "The". Fix if needed: also insert word boundaries, or fall back to a linear `title.toLowerCase().contains(query)` scan (22 movies, cheap).

---

## 5. BFS on a grid graph — best available seats

**Where:** `src/Show.java:81-101` (`findBestSeats`), called by `BookingService.autoHold` (`:94`).

**Graph model:** each seat is a vertex; each seat is connected to the four seats above, below, left and right. The graph is *implicit* (computed from row/column indexes), so no adjacency list is stored.

**Algorithm**

1. Start at the middle seat `(rows/2, cols/2)`.
2. Put it in a FIFO queue (`ArrayDeque`) and mark it seen in a `boolean[][]`.
3. Poll a seat. If it is free, add it to the result.
4. Enqueue its four unvisited neighbours inside the grid.
5. Stop when `count` free seats are collected or the queue is empty.

**Why BFS:** all edges have equal weight, so BFS visits seats in non-decreasing distance (Manhattan rings) from the centre. Taking each free seat the moment it is popped is a greedy rule that gives "closest to the centre first". Worst case the whole 8 x 12 grid is visited.

**Complexity:** O(R x Cc) time and O(R x Cc) extra space for `seen`; with 96 seats this is trivial.

**Limitation:** it prefers distance to the centre only. It does not guarantee that the chosen seats are next to each other, nor does it model aisle preference.

---

## 6. Min-heap with lazy deletion — seat-hold expiry

**Where:** `src/Show.java:21` (`PriorityQueue<Hold> byExpiry`), `:56-61` (`releaseExpired`), `:104-111` (push a new hold).

**How it works**

- A `PriorityQueue` ordered by `expiresAt` is a binary min-heap, so the hold that expires first is always at the top.
- Before any seat read or write, `releaseExpired(now)` repeatedly polls the root while `expiresAt <= now`, frees those seats, and removes the hold from the `holds` map.
- Holds that were confirmed or cancelled early stay in the heap ("lazy deletion"). When they surface, `holds.remove(id)` returns null, so their seats are not freed twice. The heap entry is discarded at that point.

**Complexity:** each hold is pushed once and popped at most once. Push and pop are O(log H); cleaning all expired holds costs O(E log H) for E expired entries. `peek` is O(1).

**Why not scan all holds every second:** that would be O(H) per check. The heap does O(log H) work per hold over its lifetime. The front end also shows a 3-minute countdown (`BookingService.HOLD_MILLIS`, `web/index.html:518`), but the server remains the authority.

---

## 7. Stack (LIFO) — undo the last booking

**Where:** `src/BookingService.java:27` (`Deque<String> undo = new ArrayDeque<>()`), `:135` (`undo.push(t.id())`), `:147-153` (`undoLast`), API route `POST /api/undo` (`Main.java:88`).

**How it works:** every confirmed ticket id is pushed on top. `undoLast` peeks at the top, cancels that ticket (which frees its seats and removes it from the stack), and returns it. `ArrayDeque` is used as the stack, which is faster than the legacy `Stack` class and gives O(1) push/peek.

**Complexity:** push/peek O(1). Note that `cancel` also calls `undo.remove(ticketId)`, a linear scan O(U) over the undo deque, so cancelling an old booking is O(U + k).

**Status:** the feature is implemented in the service and API, but the current UI only exposes cancellation; no button calls `/api/undo`.

---

## 8. Sorting and custom comparators

Java's `List.sort` is TimSort, O(n log n) worst case, stable, and adaptive to partially sorted input.

| What is sorted | Comparator | Location |
|---|---|---|
| Movies by title | `Comparator.comparing(Movie::title)` | `BookingService.java:67` |
| Shows by time `"HH:MM"` | `Comparator.comparing(s -> s.time)` | `BookingService.java:79` |
| Ticket seats by row, then column | `comparingInt(c -> c[0]).thenComparingInt(c -> c[1])` | `BookingService.java:129` |
| Tickets by id | `Comparator.comparing(Ticket::id)` | `BookingService.java:157` |
| Selected seats in the UI | custom `seatOrder` | `web/index.html:460-463` |

**Why the seat comparator matters:** seat labels are strings, and lexicographic order puts `F10` before `F2`. The comparator parses the numeric part, so tickets and the summary always read `F1, F2, ..., F10`. The server repeats the sort at confirm time (`BookingService.java:128-131`) so a ticket is correct even if a client sends seats in a different order.

**Complexity:** O(n log n) in the number of items. For seats `k <= 10`, effectively constant.

---

## 9. Grouping, arrays and the front end

**Grouping with `LinkedHashMap`** (`BookingService.java:72-84`): theatres are visited in city order and each is mapped to its list of shows for the requested movie and date. Insertion order keeps the theatre list stable, so the page does not jump between requests. Shows inside each theatre are sorted by time.

**2-D array** (`Show.java:19`): `boolean[][] taken` is a direct-address table for the 8 x 12 seat map. Reading or marking a seat is O(1); listing all taken seats is O(R x Cc).

**Front-end structures** (`web/index.html`):

- `Set` for sold seats and the user's picks: O(1) average membership (`:393`, `:405`, `:447`).
- `reduce` to total the price of picked seats (`:422`).
- `Map` to collapse duplicate price tiers for the "How many seats?" modal (`:362`).
- Circular carousel index `i = (k + n) % n` (`:203`) — an array traversed as a ring, O(1) per slide, with `setInterval` every 3.5 s.
- Debounce on the movie search: `clearTimeout` + `setTimeout(..., 180)` (`:264-269`) so typing does not fire a request per keystroke.
- Hash-free routing: `location.pathname.split('/')` (`:175`) decides which page function runs.

**Theatre search** (`web/index.html:325-352`): a linear case-insensitive substring scan over at most 10 theatres, with language/format filters applied by `Array.filter`. O(T) per keystroke, which is fine at this size; a trie would be over-engineering here.

---

## 10. Supporting algorithms

| Technique | Where | Purpose | Cost |
|---|---|---|---|
| Regex field extraction | `Main.java:263-270` | pull `showId`, `seats`, etc. out of a small JSON body without a JSON library | O(body length) per key |
| Validation regex | `Main.java:179-180` | phone `\d{10}`, email shape | O(input length) |
| Query-string parsing | `Main.java:247-257` | split on `&` and `=`, URL-decode | O(query length) |
| Slug generation | `Util.java:5-7` | lower-case, replace non-alphanumerics with `-`, trim hyphens | O(string length) |
| Date range generation | `Seed.java:59-60` | `today.datesUntil(today.plusDays(8))` builds today + next 7 days | O(8) |
| Staggered schedule | `Seed.java:70-71` | modular arithmetic `(ti + 5) % 12` gives each theatre different time slots | O(1) |
| Past-show filter | `Main.java:118-127` | `startsAt().isAfter(now)` removes shows that already began | O(shows on that date) |
| PDF cross-reference table | `Pdf.java:29-37` | record byte offset of each object in an `ArrayList`, then emit `xref` | O(objects) |
| PDF text escaping | `Pdf.java:49-57` | backslash-escape `(`, `)`, `\`; replace non-ASCII | O(characters) |
| Debounce | `web/index.html:264-270` | delay search until typing pauses | O(1) per keystroke |

---

## 11. Complexity of every main operation

| Operation | Method | Time | Space | Notes |
|---|---|---|---|---|
| List cities | `BookingService.cities()` | O(C) | O(C) | TreeMap key iteration, already sorted |
| Movie by id/slug | `movieById`, `movieBySlug` | O(1) avg | — | HashMap |
| Movies in a city | `moviesInCity` | O(S + M log M + L + K) | O(M) | scans all 63,360 shows; the dominant cost |
| Movie prefix search | `MovieTrie.search` | O(L + K) | O(K) | independent of catalogue size |
| Shows for movie/city/date | `showsFor` | O(T x S + K log K) | O(T + K) | ~10 x 63,360 checks per request |
| Seat map read | `seatsJson` / `takenLabels` | O(R x Cc) | O(taken) | 96 seats |
| Auto-pick + hold | `autoHold` | O(R x Cc + log H) | O(R x Cc) | BFS plus heap push |
| Manual hold | `manualHold` | O(k + log H) | O(k) | k <= 10 |
| Release expired holds | `releaseExpired` | O(E log H) | O(1) extra | lazy deletion |
| Confirm booking | `confirm` | O(k log k + log H) | O(k) | sort seats for the ticket |
| Cancel booking | `cancel` | O(k + U) | O(1) | releases seats; scans undo deque |
| Undo last booking | `undoLast` | O(k + U) | O(1) | peek + cancel |
| List bookings | `allTickets` | O(B log B) | O(B) | sort by ticket id |
| Generate PDF | `Pdf.ticket` | O(total text) | O(total text) | byte-offset table |

---

## 12. How each feature uses DSA

| Feature | DSA involved |
|---|---|
| 12 cities in alphabetical order | `TreeMap` keys, in-order traversal |
| 22 movies per city, searchable by typing | `HashMap` lookup + `Trie` prefix search + sort by title |
| 10 theatres with different timings | `LinkedHashMap` grouping + sort by time |
| Language (Hindi/English) and 2D/3D filters | `Array.filter` linear filtering |
| 8 x 12 seat map with sold/selected states | 2-D boolean array + `Set` membership |
| "Best seats" auto-pick | BFS on the seat grid |
| Temporary seat hold for 3 minutes | `HashMap` + min-heap + lazy deletion |
| Manual seat selection capped at 10 | `Set` + size check |
| Ticket ID and seat order | `HashMap` + custom numeric comparator |
| "How many seats?" price tiers | `Map` de-duplication, constant tier arrays |
| Cancellation and seat release | hash lookup + O(k) array writes |
| Undo last booking | `ArrayDeque` stack |
| Date strip and past-show filtering | date range generation + `LocalDateTime` comparison |
| PDF ticket | sequential byte-offset table |
| Home poster carousel | circular array indexing with `%` |

---

## 13. Honest limitations and simple improvements

1. **Catalogue queries scan all shows.** `moviesInCity` and `showsFor` loop over the whole `shows` map (63,360 entries). Fine for a demo, but the natural fix is a nested index such as `Map<city, Map<movieId, Map<date, List<Show>>>>`, which would make each query proportional to the answer size. A database would provide the same with indexed columns.
2. **Movie search is prefix-only.** "dark" misses "The Dark Knight". Add word-prefix insertion or a linear `contains` fallback.
3. **Auto-picked seats are not guaranteed adjacent.** BFS collects the nearest free seats one by one. To force a block, search each row for `count` consecutive free cells within a distance limit.
4. **Everything is in memory.** Restarting the Java process clears bookings and holds; scaling to multiple servers would need a database or shared cache.
5. **`synchronized` methods serialise access.** Adequate for a single-process demo; a production system would use finer-grained locks or a database transaction.
6. **The undo API is not wired to the UI.** `/api/undo` works, but no button calls it.

---

## 14. Quick viva answers

- **Why a `HashMap` for shows and tickets?** Ids arrive on every request; hashing gives average O(1) instead of scanning tens of thousands of records.
- **Why a `TreeMap` for cities?** The UI needs alphabetical order; a red-black tree maintains order on insert, so no sort is needed per request.
- **Why a trie for movie search?** Lookup depends on the typed prefix length, not the catalogue size; shared prefixes share nodes.
- **Why BFS for seats?** The seat map is an unweighted grid graph, so BFS visits seats in order of distance from the centre; that is exactly the "best available" rule.
- **Why a min-heap for holds?** The earliest expiry is always needed first; a heap gives O(log H) insert and O(log H) removal instead of rescanning every hold.
- **Why is the seat sort duplicated on the server?** The client could be stale or malicious; the server must guarantee `F1, F2, ..., F10` and the correct total.
- **What is the undo structure?** A stack (`ArrayDeque`) of ticket ids; last booked is the first undone.
- **What would you change at 10 million shows?** Replace the full scans with keyed indexes or a database, keep the same trie/BFS/heap logic.

---

## 15. Conclusion

The project uses a small but complete set of classic data structures, each chosen for a real operation in the booking flow: hash tables for constant-time identity lookups, a balanced tree for ordered cities, a trie for prefix search, a 2-D array for the seat map, BFS for seat recommendation, a min-heap for time-based hold expiry, a stack for undo, and sorting/grouping for stable presentation. The algorithms are simple enough to explain in a viva line by line, and the complexity table shows exactly where the code is fast and where a larger dataset would need indexing.
