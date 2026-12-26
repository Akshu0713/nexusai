package com.nexusai.ingestion;

/** A passage that remembers its page, so an answer can cite it. */
public record Chunk(int pageNumber, String content) {
}
