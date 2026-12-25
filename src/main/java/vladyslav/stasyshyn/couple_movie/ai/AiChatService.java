package vladyslav.stasyshyn.couple_movie.ai;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import vladyslav.stasyshyn.couple_movie.translation.ContentLanguage;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmException;
import vladyslav.stasyshyn.couple_movie.ai.store.AiChatMessage;
import vladyslav.stasyshyn.couple_movie.ai.store.AiChatMessageRepository;
import vladyslav.stasyshyn.couple_movie.ai.store.AiConversation;
import vladyslav.stasyshyn.couple_movie.ai.store.AiConversationRepository;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.AiBudgetExceededException;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;
import vladyslav.stasyshyn.couple_movie.exception.ServiceUnavailableException;
import vladyslav.stasyshyn.couple_movie.limits.EntitlementService;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMemberRepository;
import vladyslav.stasyshyn.couple_movie.safety.AiChatSwitch;
import vladyslav.stasyshyn.couple_movie.safety.SafetyLog;
import vladyslav.stasyshyn.couple_movie.validation.InputBounds;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * IMP-16: AI chat v2 around {@link ChatEngine}: checks (AI on, input, daily budget, plan quota) before the stream
 * starts, chat memory per conversation, and the Server-Sent Events stream. A failed answer gives the message back
 * to the allowance it was taken from (IMP-08, IMP-14).
 * <p>R-24: a failed turn says why in plain words (busy, too slow, unavailable) with a stable code the app turns
 * into a Retry button, removes the unanswered question from the memory (so a retry does not repeat it), and logs
 * the cause without user text. A comment line every few seconds keeps proxies from closing a quiet stream.
 */
@Slf4j
@Service
public class AiChatService {

    static final String AI_OFF = "AI chat is turned off right now.";
    static final String AI_FAILED = "The AI is unavailable right now. Please try again in a moment.";
    static final String AI_BUSY = "The AI is very busy right now. Please try again in a minute.";
    static final String AI_TIMEOUT = "The AI took too long to answer. Please try again.";
    private static final long HEARTBEAT_SECONDS = 15;
    private static final int TITLE_CHARS = 60;
    private static final int CONVERSATIONS_LISTED = 50;
    private static final Pattern FILM_LINK = Pattern.compile("\\[[^\\[\\]\\n]{1,200}]\\(movie://(tt\\d{1,10})\\)");

    private final ObjectProvider<LlmClient> llm;
    private final ChatTools tools;
    private final SpendGuard spend;
    private final AiChatProperties props;
    private final EntitlementService entitlements;
    private final AiConversationRepository conversations;
    private final AiChatMessageRepository messages;
    private final UserRepository users;
    private final WatchGroupMemberRepository members;
    private final AiChatSwitch aiSwitch;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final ScheduledExecutorService heartbeats = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "ai-chat-heartbeat");
        t.setDaemon(true);
        return t;
    });

    public AiChatService(ObjectProvider<LlmClient> llm, ChatTools tools, SpendGuard spend, AiChatProperties props,
                         EntitlementService entitlements, AiConversationRepository conversations, AiChatMessageRepository messages,
                         UserRepository users, WatchGroupMemberRepository members, AiChatSwitch aiSwitch) {
        this.llm = llm;
        this.tools = tools;
        this.spend = spend;
        this.props = props;
        this.entitlements = entitlements;
        this.conversations = conversations;
        this.messages = messages;
        this.users = users;
        this.members = members;
        this.aiSwitch = aiSwitch;
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
        heartbeats.shutdownNow();
    }

    /** Starts one answer. Everything that can be refused is refused here, before the stream opens. */
    public SseEmitter stream(User user, String message, String conversationId) {
        return stream(user, message, conversationId, Locale.ENGLISH);
    }

    /** P5.2: {@code locale} (from Accept-Language) sets the language of the reply. */
    public SseEmitter stream(User user, String message, String conversationId, Locale locale) {
        if (message == null || message.isBlank()) {
            throw new BadRequestException("EMPTY_MESSAGE", "Message cannot be empty");
        }
        InputBounds.maxLength(message, "Message", InputBounds.MAX_CHAT_MESSAGE);
        AiConversation existing = null;
        if (conversationId != null && !conversationId.isBlank()) {
            existing = own(user, conversationId);
        }
        LlmClient client = llm.getIfAvailable();
        if (client == null || !aiSwitch.isOn()) {
            throw new ServiceUnavailableException("AI_UNAVAILABLE", AI_OFF);
        }
        if (!spend.hasBudget()) {
            throw new AiBudgetExceededException();
        }
        // IMP-14: free 3 a week, Solo 300 a month, Duo 600 a month shared by the couple.
        EntitlementService.AiChatCharge charge = entitlements.chargeAiChat(user);

        LocalDateTime now = now();
        AiConversation conversation = existing != null ? existing
                : conversations.save(new AiConversation(UUID.randomUUID(), user.getId(), title(message), now, now));
        List<ChatEngine.HistoryMessage> history = messages.findByConversationIdOrderByIdAsc(conversation.getId()).stream()
                .map(m -> new ChatEngine.HistoryMessage(m.getRole() == AiChatMessage.Role.USER, m.getContent()))
                .toList();
        AiChatMessage question = messages.save(new AiChatMessage(null, conversation.getId(), AiChatMessage.Role.USER, message, now));

        SseEmitter emitter = new SseEmitter(props.streamTimeout().toMillis());
        emitter.onTimeout(() -> log.warn("AI chat stream timed out after {}", props.streamTimeout()));
        ChatEngine engine = new ChatEngine(client, tools, spend, props);
        PiiRedactor redactor = new PiiRedactor(knownNames(user));
        // Queue the first event before the worker exists. Spring writes queued events, and with them the response
        // headers, on the request thread when it initialises the emitter. Later sends from the worker then only
        // write body bytes, so they never touch the header map while the request thread still reads it.
        send(emitter, new ChatEvent.Meta(conversation.getId().toString()));
        ReplyLanguage language = ReplyLanguage.of(locale);
        ScheduledFuture<?> heartbeat = heartbeats.scheduleAtFixedRate(() -> heartbeat(emitter),
                HEARTBEAT_SECONDS, HEARTBEAT_SECONDS, TimeUnit.SECONDS);
        executor.execute(() -> {
            try {
                answer(engine, redactor, user, conversation, question, history, charge, language, emitter);
            } finally {
                heartbeat.cancel(false);
            }
        });
        return emitter;
    }

    private void answer(ChatEngine engine, PiiRedactor redactor, User user, AiConversation conversation, AiChatMessage question,
                        List<ChatEngine.HistoryMessage> history, EntitlementService.AiChatCharge charge,
                        ReplyLanguage language, SseEmitter emitter) {
        String conversationId = conversation.getId().toString();
        boolean answered = false;
        try {
            ChatEngine.TurnOutcome outcome = engine.run(new ChatEngine.TurnRequest(question.getContent(), history, redactor,
                    new ChatTools.TurnContext(user.getId(), conversationId,
                            ContentLanguage.parse(language.tag()).orElse(ContentLanguage.ENGLISH)), language), event -> send(emitter, event));
            messages.save(new AiChatMessage(null, conversation.getId(), AiChatMessage.Role.ASSISTANT, outcome.answer(), now()));
            answered = true;
            conversation.setUpdatedAt(now());
            conversations.save(conversation);
            log.info("AI chat turn: route={} toolCalls={} tokens={} droppedFilms={}", outcome.route(),
                    outcome.toolCalls(), outcome.tokens(), outcome.droppedFilmIds().size());
            SafetyLog.aiChat(user.getId(), "answered", outcome.tokens());
            send(emitter, new ChatEvent.Done(outcome.route().name()));
            emitter.complete();
        } catch (ClientGone gone) {
            log.info("AI chat client disconnected before the answer ended");
            SafetyLog.aiChat(user.getId(), "stopped", 0);
            forget(question, answered);
            emitter.complete();
        } catch (AiBudgetExceededException e) {
            log.warn("AI chat turn failed: code={}", AiBudgetExceededException.CODE);
            forget(question, answered);
            entitlements.refundAiChat(charge);
            fail(emitter, AiBudgetExceededException.CODE, AiBudgetExceededException.MESSAGE);
        } catch (RuntimeException e) {
            // IMP-03, R-24: the cause stays in the server log (types and code line, no user text); the user gets a
            // plain reason and the app offers a retry.
            Failure failure = failure(e);
            log.error("AI chat turn failed for user {}: code={} cause={}", user.getId(), failure.code(), ChatEngine.safeCause(e));
            forget(question, answered);
            entitlements.refundAiChat(charge);
            fail(emitter, failure.code(), failure.message());
        }
    }

    /** The stable code and the plain English reason for a failed turn. */
    record Failure(String code, String message) {
    }

    static Failure failure(RuntimeException e) {
        if (e instanceof LlmException llmException) {
            return switch (llmException.kind()) {
                case BUSY -> new Failure("AI_BUSY", AI_BUSY);
                case TIMEOUT -> new Failure("AI_TIMEOUT", AI_TIMEOUT);
                default -> new Failure("AI_FAILED", AI_FAILED);
            };
        }
        return new Failure("AI_FAILED", AI_FAILED);
    }

    /** An unanswered question leaves the memory, so the retry is not a second copy of it. */
    private void forget(AiChatMessage question, boolean answered) {
        if (answered) {
            return;
        }
        try {
            messages.delete(question);
        } catch (RuntimeException e) {
            log.warn("AI chat could not remove an unanswered message: {}", ChatEngine.safeCause(e));
        }
    }

    private static void heartbeat(SseEmitter emitter) {
        try {
            emitter.send(SseEmitter.event().comment("ping"));
        } catch (IOException | IllegalStateException e) {
            // The stream ended; the worker notices on its next send.
        }
    }

    public List<Map<String, Object>> list(User user) {
        return conversations.findByUserIdOrderByUpdatedAtDesc(user.getId(), PageRequest.of(0, CONVERSATIONS_LISTED)).stream()
                .map(c -> Map.<String, Object>of("id", c.getId().toString(), "title", c.getTitle(), "updatedAt", c.getUpdatedAt()))
                .toList();
    }

    /** The stored messages, with film cards rebuilt from the catalogue for every film link in an answer. */
    public Map<String, Object> get(User user, String conversationId) {
        return get(user, conversationId, null);
    }

    /** F-13: with film cards in the language of {@code locale} (Accept-Language). */
    public Map<String, Object> get(User user, String conversationId, Locale locale) {
        String filmLanguage = ContentLanguage.of(locale);
        AiConversation c = own(user, conversationId);
        List<Map<String, Object>> out = new ArrayList<>();
        for (AiChatMessage m : messages.findByConversationIdOrderByIdAsc(c.getId())) {
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("role", m.getRole() == AiChatMessage.Role.USER ? "user" : "assistant");
            view.put("content", m.getContent());
            view.put("cards", m.getRole() == AiChatMessage.Role.USER ? List.of() : cards(m.getContent(), filmLanguage));
            out.add(view);
        }
        return Map.of("id", c.getId().toString(), "title", c.getTitle(), "messages", out);
    }

    @Transactional
    public void delete(User user, String conversationId) {
        conversations.delete(own(user, conversationId));
    }

    private List<ChatEvent.FilmCard> cards(String content, String filmLanguage) {
        Map<String, ChatEvent.FilmCard> cards = new LinkedHashMap<>();
        Matcher m = FILM_LINK.matcher(content);
        while (m.find()) {
            String id = m.group(1);
            if (!cards.containsKey(id)) {
                tools.film(id, filmLanguage).ifPresent(card -> cards.put(id, card));
            }
        }
        return List.copyOf(cards.values());
    }

    private AiConversation own(User user, String conversationId) {
        return parse(conversationId).flatMap(id -> conversations.findByIdAndUserId(id, user.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Conversation not found"));
    }

    static Optional<UUID> parse(String id) {
        try {
            return Optional.of(UUID.fromString(id));
        } catch (IllegalArgumentException | NullPointerException e) {
            return Optional.empty();
        }
    }

    /** Names, usernames and emails of the user, the partner and the group members: replaced before the model. */
    private List<String> knownNames(User user) {
        List<User> people = new ArrayList<>();
        people.add(user);
        if (user.getPartnerId() != null) {
            users.findById(user.getPartnerId()).ifPresent(people::add);
        }
        members.findByUserId(user.getId()).forEach(own -> members.findByGroupId(own.getGroupId()).stream()
                .filter(m -> !m.getUserId().equals(user.getId()))
                .forEach(m -> users.findById(m.getUserId()).ifPresent(people::add)));
        List<String> names = new ArrayList<>();
        for (User p : people) {
            names.add(p.getFirstName());
            names.add(p.getLastName());
            names.add(p.getDisplayUsername());
            names.add(p.getEmail());
        }
        return names;
    }

    private static void fail(SseEmitter emitter, String code, String message) {
        try {
            send(emitter, new ChatEvent.Error(code, message));
            emitter.complete();
        } catch (ClientGone gone) {
            emitter.complete();
        }
    }

    static void send(SseEmitter emitter, ChatEvent event) {
        Object data = switch (event) {
            case ChatEvent.Meta m -> Map.of("conversationId", m.conversationId());
            case ChatEvent.Token t -> Map.of("text", t.text());
            case ChatEvent.Card c -> c.film();
            case ChatEvent.Action a -> a.action();
            case ChatEvent.Done d -> Map.of("route", d.route());
            case ChatEvent.Error e -> Map.of("code", e.code(), "message", e.message());
        };
        try {
            emitter.send(SseEmitter.event().name(event.name()).data(data, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            throw new ClientGone(e);
        }
    }

    private static String title(String message) {
        String line = message.strip().replaceAll("\\s+", " ");
        return line.length() <= TITLE_CHARS ? line : line.substring(0, TITLE_CHARS - 1) + "…";
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    /** The browser went away; stop working on the answer. */
    static final class ClientGone extends RuntimeException {
        ClientGone(Throwable cause) {
            super(cause);
        }
    }
}
