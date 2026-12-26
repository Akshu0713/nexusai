package com.nexusai.chat;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Passages scoring below minScore are treated as irrelevant. Tune it against real questions. */
@ConfigurationProperties("app.chat")
public record ChatProperties(double minScore) {
}
