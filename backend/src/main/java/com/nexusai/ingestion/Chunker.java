package com.nexusai.ingestion;

import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Splits one page into overlapping passages. Sizes are in characters (roughly 300 tokens) and are
 * a starting point: small passages help a small chat model pick the right fact.
 */
@Component
public class Chunker {

    static final int SIZE = 1200;
    static final int OVERLAP = 200;

    public List<Chunk> split(int pageNumber, String pageText) {
        String text = pageText.replace("\u0000", "").strip();   // PostgreSQL rejects NUL characters
        List<Chunk> chunks = new ArrayList<>();
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(start + SIZE, text.length());
            if (end < text.length()) {
                end = breakPoint(text, start, end);
            }
            chunks.add(new Chunk(pageNumber, text.substring(start, end).strip()));
            if (end == text.length()) {
                break;
            }
            start = end - OVERLAP;
        }
        return chunks;
    }

    /** Prefers to cut at a line, sentence or word boundary in the second half of the window. */
    private static int breakPoint(String text, int start, int end) {
        for (String separator : new String[] {"\n", ". ", " "}) {
            int at = text.lastIndexOf(separator, end - 1);
            if (at > start + SIZE / 2) {
                return at + separator.length();
            }
        }
        return end;
    }
}
