package vladyslav.stasyshyn.couple_movie.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import vladyslav.stasyshyn.couple_movie.entity.User;

import java.time.LocalDate;
import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByEmail(String email);

    Optional<User> findByDisplayUsername(String displayUsername);

    Optional<User> findByStripeSubscriptionId(String stripeSubscriptionId);

    /** IMP-08: loads the user with a row lock (SELECT ... FOR UPDATE) until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") Long id);

    /** Pauses, bans ({@code type}) or restores (both null) an account and ends its sessions. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            UPDATE users SET block_type = CAST(:type AS varchar), blocked_until = CAST(:until AS timestamp),
              token_version = token_version + 1
            WHERE id = :id
            """, nativeQuery = true)
    int setBlock(@Param("id") Long id, @Param("type") String type, @Param("until") java.time.LocalDateTime until);

    // IMP-08 (D-17): conditional counter updates; 1 row = counted, 0 rows = limit reached.

    @Modifying
    @Query(value = """
            UPDATE users SET
              ai_search_prompts_today = CASE WHEN last_ai_search_date = :today
                                             THEN COALESCE(ai_search_prompts_today, 0) + 1 ELSE 1 END,
              last_ai_search_date = :today
            WHERE id = :id
              AND (last_ai_search_date IS DISTINCT FROM :today OR COALESCE(ai_search_prompts_today, 0) < :limit)
            """, nativeQuery = true)
    int consumeAiSearch(@Param("id") Long id, @Param("today") LocalDate today, @Param("limit") int limit);

    @Modifying
    @Query(value = """
            UPDATE users SET
              surprise_me_rolls_today = CASE WHEN last_surprise_me_date = :today
                                             THEN COALESCE(surprise_me_rolls_today, 0) + 1 ELSE 1 END,
              last_surprise_me_date = :today
            WHERE id = :id
              AND (last_surprise_me_date IS DISTINCT FROM :today OR COALESCE(surprise_me_rolls_today, 0) < :limit)
            """, nativeQuery = true)
    int consumeSurpriseMe(@Param("id") Long id, @Param("today") LocalDate today, @Param("limit") int limit);

    @Modifying
    @Query(value = """
            UPDATE users SET
              ai_chat_messages_this_week = CASE WHEN ai_chat_week_start = :week
                                                THEN ai_chat_messages_this_week + 1 ELSE 1 END,
              ai_chat_week_start = :week
            WHERE id = :id
              AND (ai_chat_week_start IS DISTINCT FROM :week OR ai_chat_messages_this_week < :limit)
            """, nativeQuery = true)
    int consumeAiChat(@Param("id") Long id, @Param("week") LocalDate weekStart, @Param("limit") int limit);

    @Modifying
    @Query(value = """
            UPDATE users SET ai_chat_messages_this_week = ai_chat_messages_this_week - 1
            WHERE id = :id AND ai_chat_week_start = :week AND ai_chat_messages_this_week > 0
            """, nativeQuery = true)
    int refundAiChat(@Param("id") Long id, @Param("week") LocalDate weekStart);

    // IMP-14: paid AI chat allowance per calendar month; poolId is the user whose plan pays (a Duo couple shares it).
    @Modifying
    @Query(value = """
            UPDATE users SET
              ai_chat_messages_this_month = CASE WHEN ai_chat_month_start = :month
                                                 THEN ai_chat_messages_this_month + 1 ELSE 1 END,
              ai_chat_month_start = :month
            WHERE id = :id
              AND (ai_chat_month_start IS DISTINCT FROM :month OR ai_chat_messages_this_month < :limit)
            """, nativeQuery = true)
    int consumeAiChatMonthly(@Param("id") Long poolId, @Param("month") LocalDate monthStart, @Param("limit") int limit);

    @Modifying
    @Query(value = """
            UPDATE users SET ai_chat_messages_this_month = ai_chat_messages_this_month - 1
            WHERE id = :id AND ai_chat_month_start = :month AND ai_chat_messages_this_month > 0
            """, nativeQuery = true)
    int refundAiChatMonthly(@Param("id") Long poolId, @Param("month") LocalDate monthStart);

    /** IMP-14: starts the Duo trial only if this account never had one; 1 row = started, 0 = already used. */
    @Modifying
    @Query(value = "UPDATE users SET duo_trial_ends_at = :endsAt WHERE id = :id AND duo_trial_ends_at IS NULL",
            nativeQuery = true)
    int startDuoTrial(@Param("id") Long id, @Param("endsAt") java.time.LocalDateTime endsAt);

    /** F-02: counts one live swipe session started this ISO week; 0 rows = the free weekly allowance is used up. */
    @Modifying
    @Query(value = """
            UPDATE users SET
              live_swipe_sessions_this_week = CASE WHEN live_swipe_week_start = :week
                                                   THEN live_swipe_sessions_this_week + 1 ELSE 1 END,
              live_swipe_week_start = :week
            WHERE id = :id
              AND (live_swipe_week_start IS DISTINCT FROM :week OR live_swipe_sessions_this_week < :limit)
            """, nativeQuery = true)
    int consumeLiveSwipeSession(@Param("id") Long id, @Param("week") LocalDate weekStart, @Param("limit") int limit);
}
