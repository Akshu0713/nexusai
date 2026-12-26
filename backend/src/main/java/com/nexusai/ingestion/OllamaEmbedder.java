package com.nexusai.ingestion;

import java.util.List;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Component;

/** nomic-embed-text is trained with task prefixes: passages and questions must be marked differently. */
@Component
public class OllamaEmbedder implements Embedder {

    private final EmbeddingModel model;

    public OllamaEmbedder(EmbeddingModel model) {
        this.model = model;
    }

    @Override
    public List<float[]> embedDocuments(List<String> texts) {
        return model.embed(texts.stream().map(t -> "search_document: " + t).toList());
    }

    @Override
    public float[] embedQuery(String text) {
        return model.embed("search_query: " + text);
    }
}
