package com.nexusai.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Model and dimension travel together. The chat model is configured separately and has no say here. */
@ConfigurationProperties("app.ai.embedding")
public record EmbeddingProperties(String model, int dimensions) {
}
