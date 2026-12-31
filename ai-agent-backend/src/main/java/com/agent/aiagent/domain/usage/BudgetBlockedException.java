package com.agent.aiagent.domain.usage;

import com.agent.aiagent.provider.chat.ChatModelFailure;

/** Safe, explicit refusal before sending the model HTTP request. */
public final class BudgetBlockedException extends ChatModelFailure {
    public BudgetBlockedException(String message) {
        super(message);
    }
}
