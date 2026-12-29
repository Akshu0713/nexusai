package com.nexusai.chat;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Decides when a question leans on earlier ones, and builds the request that rewrites it.
 * Only the user's own earlier questions are used. Earlier answers can quote documents the
 * user may have lost access to since, so they are never sent back to the model.
 */
final class FollowUp {

    /** How many earlier questions are sent. Keeps the prompt small. */
    static final int HISTORY = 3;
    private static final int MAX_EARLIER = 300;
    private static final int MAX_REWRITTEN = 300;
    private static final int SHORT_WORDS = 4;

    static final String INSTRUCTIONS = """
            Rewrite the last question so it can be understood without the earlier questions.
            Use only topics named in these questions. Do not add facts.
            If it already makes sense on its own, or is about a new topic, return it unchanged.
            Reply with the question only. Do not answer it.
            """;

    private static final Pattern LEANS_ON_CONTEXT = Pattern.compile(
            "(?i)^\\s*(?:and|also|then|what about|how about|what if)\\b"
            + "|\\b(?:it|its|they|them|their|that|this|these|those|same|he|she)\\b");

    private FollowUp() {
    }

    /** Fixed wording decides, so a clear new question is never changed by the model. */
    static boolean needsContext(String question) {
        return question.strip().split("\\s+").length <= SHORT_WORDS || LEANS_ON_CONTEXT.matcher(question).find();
    }

    /** earlier is oldest first. */
    static String prompt(List<String> earlier, String question) {
        StringBuilder text = new StringBuilder("Earlier questions:\n");
        for (String past : earlier) {
            text.append("- ").append(past.length() > MAX_EARLIER ? past.substring(0, MAX_EARLIER) : past).append('\n');
        }
        return text.append("Last question: ").append(question).append("\nRewritten question:").toString();
    }

    /** Model output is untrusted: keep one short line, otherwise fall back to what the user typed. */
    static String clean(String reply, String original) {
        String line = reply == null ? "" : reply.strip().lines().findFirst().orElse("");
        line = line.replaceFirst("(?i)^(?:rewritten|standalone) question:\\s*", "")
                .replaceAll("^[\"']+|[\"']+$", "")
                .strip();
        return line.isEmpty() || line.length() > MAX_REWRITTEN ? original : line;
    }
}
