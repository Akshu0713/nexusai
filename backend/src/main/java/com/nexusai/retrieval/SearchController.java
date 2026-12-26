package com.nexusai.retrieval;

import com.nexusai.ai.EmbeddingProperties;
import com.nexusai.ingestion.Embedder;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Returns the passages closest to a question. Chat will build its answer from the same search. */
@RestController
@RequestMapping("/api/v1/search")
public class SearchController {

    private static final int TOP = 5;

    private final SearchRepository search;
    private final Embedder embedder;
    private final EmbeddingProperties embedding;

    public SearchController(SearchRepository search, Embedder embedder, EmbeddingProperties embedding) {
        this.search = search;
        this.embedder = embedder;
        this.embedding = embedding;
    }

    record SearchRequest(@NotBlank @Size(max = 500) String question) {
    }

    @PostMapping
    List<Passage> search(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody SearchRequest request) {
        return search.search(UUID.fromString(jwt.getSubject()), embedder.embedQuery(request.question()),
                embedding.model(), TOP);
    }
}
