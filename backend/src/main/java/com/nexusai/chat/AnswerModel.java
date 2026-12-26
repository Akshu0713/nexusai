package com.nexusai.chat;

/** The only thing chat needs from a language model. Tests replace it, so they need no Ollama. */
public interface AnswerModel {

    String answer(String instructions, String prompt);
}
