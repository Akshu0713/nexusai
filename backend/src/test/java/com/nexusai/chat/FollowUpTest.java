package com.nexusai.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class FollowUpTest {

    @Test
    void onlyQuestionsThatLeanOnEarlierOnesNeedContext() {
        assertThat(FollowUp.needsContext("What about maternity leave?")).isTrue();
        assertThat(FollowUp.needsContext("How many days can I carry it forward?")).isTrue();
        assertThat(FollowUp.needsContext("And for interns?")).isTrue();
        assertThat(FollowUp.needsContext("What is the laptop replacement policy?")).isFalse();
        assertThat(FollowUp.needsContext("How do I submit expense claims online?")).isFalse();
    }

    @Test
    void thePromptListsEarlierQuestionsAndCutsLongOnes() {
        String prompt = FollowUp.prompt(List.of("x".repeat(500)), "and interns?");

        assertThat(prompt).contains("x".repeat(300)).doesNotContain("x".repeat(301))
                .contains("Last question: and interns?");
    }

    @Test
    void anUnusableRewriteFallsBackToTheTypedQuestion() {
        assertThat(FollowUp.clean("  ", "and interns?")).isEqualTo("and interns?");
        assertThat(FollowUp.clean("y".repeat(301), "and interns?")).isEqualTo("and interns?");
        assertThat(FollowUp.clean("Rewritten question: \"What is leave for interns?\"\nBecause...", "and interns?"))
                .isEqualTo("What is leave for interns?");
    }
}
