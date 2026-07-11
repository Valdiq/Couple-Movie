package vladyslav.stasyshyn.couple_movie.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import vladyslav.stasyshyn.couple_movie.model.WatchStatus;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "watch_group_movies")
public class WatchGroupMovie {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "group_id", nullable = false)
    private Long groupId;

    @Column(name = "imdb_id", nullable = false)
    private String imdbId;

    @Column(name = "title")
    private String title;

    @Column(name = "poster")
    private String poster;

    @Column(name = "year_val")
    private String year;

    @Column(name = "genre")
    private String genre;

    @Column(name = "added_by_user_id", nullable = false)
    private Long addedByUserId;

    @Enumerated(EnumType.STRING)
    @Column(name = "watch_status")
    @Builder.Default
    private WatchStatus watchStatus = WatchStatus.WATCHLIST;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;
}
