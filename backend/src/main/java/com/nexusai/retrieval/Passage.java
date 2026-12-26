package com.nexusai.retrieval;

import java.util.UUID;

public record Passage(UUID documentId, UUID chunkId, String title, int pageNumber, String content, double score) {
}
