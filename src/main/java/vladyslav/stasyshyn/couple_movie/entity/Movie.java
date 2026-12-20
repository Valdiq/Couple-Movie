package vladyslav.stasyshyn.couple_movie.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;

@Entity
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder(toBuilder = true)
@Table(name = "movies")
public class Movie {

    @Id
    @Column(name = "imdb_id", nullable = false, unique = true)
    private String imdbId;

    @Column(name = "title", nullable = false)
    private String title;

    @Column(name = "year_val")
    private String year;

    @Column(name = "type")
    private String type;

    @Column(name = "poster", columnDefinition = "TEXT")
    private String poster;

    @Column(name = "genre")
    private String genre;

    @Column(name = "director")
    private String director;

    @Column(name = "writer")
    private String writer;

    @Column(name = "plot", columnDefinition = "TEXT")
    private String plot;

    @Column(name = "runtime")
    private String runtime;

    @Column(name = "rated")
    private String rated;

    @Column(name = "actors", columnDefinition = "TEXT")
    private String actors;

    @Column(name = "language")
    private String language;

    @Column(name = "country")
    private String country;

    @Column(name = "awards", columnDefinition = "TEXT")
    private String awards;

    @Column(name = "metascore")
    private String metascore;

    @Column(name = "imdb_votes")
    private String imdbVotes;

    @Column(name = "imdb_rating")
    private Double imdbRating;

    /** F-10: the TMDB id of a series (TMDB's movie ids are a different space; films leave this empty). */
    @JsonIgnore
    @Column(name = "tmdb_id")
    private Integer tmdbId;

    /** F-10: number of seasons of a series, when TMDB has it. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Column(name = "seasons")
    private Integer seasons;

    /** F-10: number of episodes of a series, when TMDB has it. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Column(name = "episodes")
    private Integer episodes;

    /** F-10: TMDB status of a series (Returning Series, Ended, Canceled, In Production ...). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Column(name = "series_status")
    private String seriesStatus;

    /** F-10: comma-separated networks of a series (HBO, Netflix ...). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Column(name = "networks")
    private String networks;

    /** F-10: when the series fields were last fetched from TMDB; null when never asked. */
    @JsonIgnore
    @Column(name = "series_synced_at")
    private OffsetDateTime seriesSyncedAt;

    /**
     * F-13: set only on localised copies made for a response (never stored): the English catalogue title when
     * {@code title} holds a different, translated one.
     */
    @Transient
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String originalTitle;

    /** F-13: the translated tagline on localised copies, when TMDB has one. Never stored. */
    @Transient
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String tagline;

    /**
     * F-13: where the translated text of a localised copy comes from (TMDB, AI or MANUAL), so the app can credit TMDB
     * or mark a machine translation. Null on English data. Never stored.
     */
    @Transient
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String translationSource;
}
