package vladyslav.stasyshyn.couple_movie.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.safety.BlockType;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "users")
// Never return this entity from a controller; use a DTO. @JsonIgnore is a backstop (IMP-03, D-04).
public class User implements UserDetails {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "email", nullable = false, unique = true)
    private String email;

    @Column(name = "username", unique = true)
    private String displayUsername;

    @JsonIgnore
    @Column(name = "password")
    private String password;

    @Column(name = "first_name")
    private String firstName;

    @Column(name = "last_name")
    private String lastName;

    @Enumerated(EnumType.STRING)
    @Column(name = "role")
    private Role role;

    @JsonIgnore
    @Column(name = "google_id")
    private String googleId;

    @Column(name = "avatar_url", columnDefinition = "TEXT")
    private String avatarUrl;

    @CreationTimestamp
    @Column(name = "created_date", updatable = false)
    private LocalDateTime createdDate;

    @Column(name = "partner_id")
    private Long partnerId;

    @Column(name = "is_verified", nullable = false)
    @Builder.Default
    private boolean isVerified = false;

    /** Copied into every JWT; bumping it revokes all tokens issued before (IMP-04, D-16, T-09). */
    @JsonIgnore
    @Column(name = "token_version", nullable = false)
    @Builder.Default
    private int tokenVersion = 0;

    // Written only by UserRepository.setBlock (updatable = false), so saving a stale User can't undo a pause or ban.
    /** Null = active. Ask {@link #isBlocked()}, because a pause can be over. */
    @JsonIgnore
    @Enumerated(EnumType.STRING)
    @Column(name = "block_type", updatable = false)
    private BlockType blockType;

    /** UTC; null on a blocked account = until the owner undoes it. */
    @JsonIgnore
    @Column(name = "blocked_until", updatable = false)
    private LocalDateTime blockedUntil;

    @Enumerated(EnumType.STRING)
    @Column(name = "subscription_plan", nullable = false)
    @Builder.Default
    private SubscriptionPlan subscriptionPlan = SubscriptionPlan.FREE;

    /** IMP-14: end of the 7-day Duo trial. Set once by a conditional UPDATE and never cleared (trial once per account). */
    @Column(name = "duo_trial_ends_at", updatable = false)
    private LocalDateTime duoTrialEndsAt;

    /** IMP-14: slots of the Group plan this user hosts; null = no Group plan. Set by billing (mocked until IMP-18). */
    @Column(name = "group_plan_slots")
    private Integer groupPlanSlots;

    // IMP-08 (D-17): usage counters change only through the conditional UPDATEs in UserRepository
    // (updatable = false), so saving a stale User loaded at the start of a request cannot reset them.
    @Column(name = "ai_search_prompts_today", updatable = false)
    @Builder.Default
    private Integer aiSearchPromptsToday = 0;

    @Column(name = "last_ai_search_date", updatable = false)
    private LocalDate lastAiSearchDate;

    @Column(name = "surprise_me_rolls_today", updatable = false)
    @Builder.Default
    private Integer surpriseMeRollsToday = 0;

    @Column(name = "last_surprise_me_date", updatable = false)
    private LocalDate lastSurpriseMeDate;

    @Column(name = "ai_chat_messages_this_week", nullable = false, updatable = false)
    @Builder.Default
    private int aiChatMessagesThisWeek = 0;

    /** Monday (UTC) of the week {@link #aiChatMessagesThisWeek} counts. */
    @Column(name = "ai_chat_week_start", updatable = false)
    private LocalDate aiChatWeekStart;

    /** IMP-14: paid AI chat messages this calendar month (UTC); a Duo couple counts on the payer's row. */
    @Column(name = "ai_chat_messages_this_month", nullable = false, updatable = false)
    @Builder.Default
    private int aiChatMessagesThisMonth = 0;

    @Column(name = "ai_chat_month_start", updatable = false)
    private LocalDate aiChatMonthStart;

    @JsonIgnore
    @Column(name = "stripe_customer_id")
    private String stripeCustomerId;

    @JsonIgnore
    @Column(name = "stripe_subscription_id")
    private String stripeSubscriptionId;

    @Override
    @JsonIgnore
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority(role.name()));
    }

    @Override
    public String getUsername() {
        return email;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return true;
    }

    /**
     * Paused or banned right now. Not part of {@link #isAccountNonLocked()}: Spring checks that before the password,
     * which would tell strangers about the block.
     */
    @JsonIgnore
    public boolean isBlocked() {
        return blockType != null && (blockedUntil == null || blockedUntil.isAfter(LocalDateTime.now(ZoneOffset.UTC)));
    }

    /** Revokes every token issued so far (logout, password change or reset). */
    public void revokeTokens() {
        tokenVersion++;
    }

    public Integer getAiSearchPromptsToday() {
        return aiSearchPromptsToday == null ? 0 : aiSearchPromptsToday;
    }

    public Integer getSurpriseMeRollsToday() {
        return surpriseMeRollsToday == null ? 0 : surpriseMeRollsToday;
    }

    public SubscriptionPlan getSubscriptionPlan() {
        return subscriptionPlan == null ? SubscriptionPlan.FREE : subscriptionPlan;
    }
}
