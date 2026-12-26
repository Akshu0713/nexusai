package com.nexusai.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ChunkerTest {

    private final Chunker chunker = new Chunker();

    @Test
    void longPagesBecomeOverlappingPassagesThatKeepThePageNumber() {
        String text = "Leave must be approved by a manager. ".repeat(100);

        var chunks = chunker.split(7, text);

        assertThat(chunks).hasSizeGreaterThan(2).allSatisfy(c -> {
            assertThat(c.pageNumber()).isEqualTo(7);
            assertThat(c.content().length()).isLessThanOrEqualTo(Chunker.SIZE);
        });
        assertThat(chunks.get(0).content()).contains(chunks.get(1).content().substring(0, 100));
    }

    @Test
    void blankPagesProduceNothing() {
        assertThat(chunker.split(1, "  \n ")).isEmpty();
    }
}
