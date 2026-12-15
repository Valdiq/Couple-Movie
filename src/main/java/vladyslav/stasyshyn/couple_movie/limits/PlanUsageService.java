package vladyslav.stasyshyn.couple_movie.limits;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;

/**
 * IMP-08 (D-17), IMP-14: usage counters. Each call is one conditional UPDATE, so parallel requests
 * cannot pass the limit: PostgreSQL re-checks the WHERE clause after waiting for the row lock.
 * Days and weeks are UTC, never the server time zone.
 */
@Service
@RequiredArgsConstructor
public class PlanUsageService {

    private final UserRepository userRepository;
    private final PlanLimitsProperties limits;

    /** Counts one AI search; false when today's free allowance is used up. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean tryConsumeAiSearch(Long userId) {
        return userRepository.consumeAiSearch(userId, today(), limits.free().aiSearchPerDay()) == 1;
    }

    /** Counts one Surprise Me roll; false when today's free allowance is used up. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean tryConsumeSurpriseMe(Long userId) {
        return userRepository.consumeSurpriseMe(userId, today(), limits.free().surpriseMePerDay()) == 1;
    }

    /** Counts one AI chat message; false when this week's free allowance is used up. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean tryConsumeAiChat(Long userId) {
        return tryConsumeAiChat(userId, today());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean tryConsumeAiChat(Long userId, LocalDate today) {
        return userRepository.consumeAiChat(userId, weekStart(today), limits.free().aiChatPerWeek()) == 1;
    }

    /** Gives a chat message back when the AI call failed, so an outage does not use up the allowance. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void refundAiChat(Long userId) {
        userRepository.refundAiChat(userId, weekStart(today()));
    }

    /** IMP-14: counts one paid AI chat message on the pool's monthly counter; false when the month is used up. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean tryConsumeAiChatMonthly(Long poolId, int limit) {
        return userRepository.consumeAiChatMonthly(poolId, monthStart(today()), limit) == 1;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void refundAiChatMonthly(Long poolId) {
        userRepository.refundAiChatMonthly(poolId, monthStart(today()));
    }

    /**
     * F-02: counts one free live swipe session this ISO week; false when the allowance is used up. Joins the
     * caller's transaction, so a session that fails to start does not use up the allowance.
     */
    @Transactional
    public boolean tryConsumeLiveSwipeSession(Long userId) {
        return userRepository.consumeLiveSwipeSession(userId, weekStart(today()),
                limits.free().liveSwipeSessionsPerWeek()) == 1;
    }

    static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    static LocalDate monthStart(LocalDate day) {
        return day.withDayOfMonth(1);
    }

    static LocalDate weekStart(LocalDate day) {
        return day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }
}
