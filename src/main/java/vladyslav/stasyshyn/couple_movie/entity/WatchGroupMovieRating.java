package vladyslav.stasyshyn.couple_movie.entity;

import jakarta.persistence.*;
import lombok.*;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "watch_group_movie_ratings")
public class WatchGroupMovieRating {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "group_movie_id", nullable = false)
    private Long groupMovieId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "rating")
    private Double rating;

    @Column(name = "wants_to_watch")
    @Builder.Default
    private Boolean wantsToWatch = true;

    public boolean isWantsToWatch() {
        return wantsToWatch != null && wantsToWatch;
    }
}
