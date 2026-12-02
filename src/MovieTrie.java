import java.util.*;

/**
 * Prefix search for movie titles.
 * DSA: a Trie (prefix tree). Each node holds children keyed by character.
 * Lookup costs O(length of prefix), not O(number of movies).
 */
public class MovieTrie {
    private static class Node {
        final Map<Character, Node> children = new TreeMap<>();
        final List<String> movieIds = new ArrayList<>();
    }

    private final Node root = new Node();

    public void insert(String title, String movieId) {
        Node cur = root;
        for (char ch : title.toLowerCase().toCharArray()) {
            cur = cur.children.computeIfAbsent(ch, k -> new Node());
            cur.movieIds.add(movieId); // every prefix node remembers the movies under it
        }
    }

    /** Returns ids of movies whose title starts with the given prefix. */
    public List<String> search(String prefix) {
        Node cur = root;
        for (char ch : prefix.toLowerCase().toCharArray()) {
            cur = cur.children.get(ch);
            if (cur == null) return List.of();
        }
        return new ArrayList<>(new LinkedHashSet<>(cur.movieIds));
    }
}
