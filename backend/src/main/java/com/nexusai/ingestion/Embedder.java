package com.nexusai.ingestion;

import java.util.List;

/** The only thing the application needs from an embedding model. Tests replace it, so they need no Ollama. */
public interface Embedder {

    List<float[]> embedDocuments(List<String> texts);

    float[] embedQuery(String text);
}
