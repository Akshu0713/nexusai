package com.nexusai.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class SourcesTest {

    private static final List<String> PASSAGES = List.of(
            "A query with LIMIT returns the highest salaries.",
            "A primary key uniquely identifies each record in a table.");

    @Test
    void usesTheNumbersTheModelCited() {
        assertThat(Sources.numbers("It identifies records [1]. Also [9].", PASSAGES)).containsExactly(1);
    }

    @Test
    void withoutACitationListsOnlyTheClosestPassage() {
        assertThat(Sources.numbers("A primary key uniquely identifies each record.", PASSAGES)).containsExactly(2);
    }

    @Test
    void theSnippetStartsAtTheMatchingLine() {
        String passage = "Unrelated salary text.\n".repeat(20)
                + "A primary key uniquely identifies each record.\n" + "More unrelated text.\n".repeat(20);

        String snippet = Sources.snippet(passage, "A primary key uniquely identifies each record.");

        assertThat(snippet).contains("primary key uniquely identifies").startsWith("… ").endsWith(" …");
        assertThat(snippet.length()).isLessThanOrEqualTo(304);
    }

    @Test
    void aCitationThatPointsNowhereIsRemoved() {
        assertThat(Sources.withoutDeadMarkers("It is a key [1]. See also [9] and [0].", 2))
                .isEqualTo("It is a key [1]. See also and.");
        assertThat(Sources.withoutDeadMarkers("[7] Read items[10] first [2]", 2)).isEqualTo(" Read items[10] first [2]");
    }

    @Test
    void aShortPassageIsQuotedWhole() {
        assertThat(Sources.snippet(PASSAGES.get(1), "key")).isEqualTo(PASSAGES.get(1));
    }
}
