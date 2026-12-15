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
 * @param streamTimeout         longest one streamed answer may take
 */
@ConfigurationProperties(prefix = "app.ai.chat")
public record AiChatProperties(
        @DefaultValue("gemini-3.5-flash") String chatModel,
        @DefaultValue("gemini-3.5-flash-lite") String routerModel,
        @DefaultValue("2048") int maxOutputTokens,
        @DefaultValue("256") int routerMaxOutputTokens,
        @DefaultValue("4") int maxToolCallsPerTurn,
        @DefaultValue("24000") int maxTokensPerTurn,
        @DefaultValue("12") int historyMessages,
        @DefaultValue("6000") int toolResultMaxChars,
        @DefaultValue("3000000") long dailyTokenBudget,
        @DefaultValue("30m") Duration actionTtl,
        @DefaultValue("120s") Duration streamTimeout) {
}
