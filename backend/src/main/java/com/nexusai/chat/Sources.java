package com.nexusai.chat;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Picks which passage to show for an answer and which part of it to quote. It compares shared words,
 * so it points the reader to the likeliest place; it does not prove the answer came from there.
 */
final class Sources {

    private static final Pattern MARKER = Pattern.compile("\\[(\\d{1,2})]");
    private static final Pattern SPACED_MARKER = Pattern.compile("(?:\\s+|^)\\[(\\d{1,2})]");
    private static final int SNIPPET = 300;

    private Sources() {
    }

    /**
     * The passage numbers the model cited. A small model often cites none; then only the passage
     * sharing the most words with the answer is listed, the best-ranked one on a tie.
     */
    static List<Integer> numbers(String answer, List<String> passages) {
        List<Integer> cited = MARKER.matcher(answer).results()
                .map(m -> Integer.parseInt(m.group(1)))
                .filter(n -> n >= 1 && n <= passages.size())
                .distinct()
                .sorted()
                .toList();
        if (!cited.isEmpty()) {
            return cited;
        }
        Set<String> wanted = words(answer);
        int best = 0;
        for (int i = 1; i < passages.size(); i++) {
            if (shared(wanted, passages.get(i)) > shared(wanted, passages.get(best))) {
                best = i;
            }
        }
        return List.of(best + 1);
    }

    /**
     * Removes citations such as [9] when only four passages were sent: they point nowhere.
     * Only a marker after a space is a citation, so code like items[10] is left alone.
     */
    static String withoutDeadMarkers(String answer, int passages) {
        return SPACED_MARKER.matcher(answer).replaceAll(m -> {
            int number = Integer.parseInt(m.group(1));
            return number >= 1 && number <= passages ? Matcher.quoteReplacement(m.group()) : "";
        });
    }

    /** Up to 300 characters, starting at the line that best matches the answer, cut between words. */
    static String snippet(String passage, String answer) {
        if (passage.length() <= SNIPPET) {
            return passage;
        }
        Set<String> wanted = words(answer);
        List<String> lines = passage.lines().toList();
        String best = "";
        long bestScore = -1;
        for (int i = 0; i < lines.size(); i++) {
            String window = String.join("\n", lines.subList(i, lines.size()));
            boolean cut = window.length() > SNIPPET;
            if (cut) {
                int space = window.lastIndexOf(' ', SNIPPET);
                window = window.substring(0, space > 0 ? space : SNIPPET);
            }
            long score = shared(wanted, window);
            if (score > bestScore) {
                bestScore = score;
                best = (i > 0 ? "… " : "") + window + (cut ? " …" : "");
            }
        }
        return best;
    }

    static List<Integer> all(int count) {
        return IntStream.rangeClosed(1, count).boxed().toList();
    }

    private static long shared(Set<String> wanted, String text) {
        return words(text).stream().filter(wanted::contains).count();
    }

    /** Words of three letters or more, so "a", "is" and "of" do not decide the match. */
    private static Set<String> words(String text) {
        return Arrays.stream(text.toLowerCase().split("[^\\p{L}\\p{N}]+"))
                .filter(w -> w.length() > 2)
                .collect(Collectors.toSet());
    }
}
