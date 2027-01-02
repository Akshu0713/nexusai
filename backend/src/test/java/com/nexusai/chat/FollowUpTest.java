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
        assertThat(FollowUp.needsContext("Can you please explain the second point in detail?")).isTrue();
        assertThat(FollowUp.needsContext("Could you tell me more about leave for new joiners?")).isTrue();
        assertThat(FollowUp.needsContext("What is the laptop replacement policy?")).isFalse();
        assertThat(FollowUp.needsContext("How do I submit expense claims online?")).isFalse();
    }

    @Test
    void thePromptListsEarlierQuestionsAndCutsLongOnes() {
        String prompt = FollowUp.prompt(List.of("x".repeat(500)), null, "and interns?");

        assertThat(prompt).contains("x".repeat(300)).doesNotContain("x".repeat(301))
                .contains("Last question: and interns?").doesNotContain("Previous answer");
    }

    @Test
    void thePreviousAnswerIsIncludedAndBounded() {
        String prompt = FollowUp.prompt(List.of("leave rules"), "y".repeat(900), "explain the second point");

        assertThat(prompt).contains("Previous answer:\n" + "y".repeat(600)).doesNotContain("y".repeat(601));
    }

    @Test
    void anUnusableRewriteFallsBackToTheTypedQuestion() {
        assertThat(FollowUp.clean("  ", "and interns?")).isEqualTo("and interns?");
        assertThat(FollowUp.clean("y".repeat(301), "and interns?")).isEqualTo("and interns?");
        assertThat(FollowUp.clean("Rewritten question: \"What is leave for interns?\"\nBecause...", "and interns?"))
                .isEqualTo("What is leave for interns?");
    }
}
