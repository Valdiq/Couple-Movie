package vladyslav.stasyshyn.couple_movie.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * IMP-16: AI chat settings, bound from {@code app.ai.chat}. Model names stay in {@code app.ai.chat-model} and
 * {@code app.ai.router-model}; plan quotas stay in {@code app.plan-limits}.
 *
 * @param chatModel             model that answers film questions and calls tools
 * @param routerModel           cheaper model that sorts each message (films, small talk, off-topic) and answers small talk
 * @param maxOutputTokens       output cap of one answer call (thinking tokens count against it)
 * @param routerMaxOutputTokens output cap of one router call
 * @param maxToolCallsPerTurn   tool calls the model may make while answering one message
 * @param maxTokensPerTurn      estimated tokens (in + out, all calls) after which a turn must answer without tools
 * @param historyMessages       earlier messages of the conversation sent with each new one
 * @param toolResultMaxChars    longest tool result passed to the model
 * @param dailyTokenBudget      global estimated tokens per UTC day for all users; 0 turns AI chat off
 * @param actionTtl             how long a proposed "add to list" waits for the user's confirmation
 * @param streamTimeout         longest one streamed answer may take; above {@code maxTurnDuration} plus one model call
 *                              deadline ({@code app.ai.request-timeout}) and below the Cloud Run request timeout
 * @param maxTurnDuration       R-24: no new model call starts after this; after half of it the model must answer
 */
@ConfigurationProperties(prefix = "app.ai.chat")
public record AiChatProperties(
        @DefaultValue("gemini-3.5-flash") String chatModel,
        @DefaultValue("gemini-3.5-flash-lite") String routerModel,
        @DefaultValue("8192") int maxOutputTokens,
        @DefaultValue("1024") int routerMaxOutputTokens,
        @DefaultValue("4") int maxToolCallsPerTurn,
        @DefaultValue("24000") int maxTokensPerTurn,
        @DefaultValue("12") int historyMessages,
        @DefaultValue("6000") int toolResultMaxChars,
        @DefaultValue("1000000") long dailyTokenBudget,
        @DefaultValue("30m") Duration actionTtl,
        @DefaultValue("180s") Duration streamTimeout,
        @DefaultValue("90s") Duration maxTurnDuration) {
}
