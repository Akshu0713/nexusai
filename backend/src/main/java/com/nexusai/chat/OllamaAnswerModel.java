package com.nexusai.chat;

import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.stereotype.Component;

@Component
public class OllamaAnswerModel implements AnswerModel {

    private final ChatModel model;

    public OllamaAnswerModel(ChatModel model) {
        this.model = model;
    }

    @Override
    public String answer(String instructions, String prompt) {
        return model.call(new SystemMessage(instructions), new UserMessage(prompt));
    }
}
