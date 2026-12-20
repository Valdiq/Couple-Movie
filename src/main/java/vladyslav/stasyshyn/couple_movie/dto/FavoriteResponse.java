package vladyslav.stasyshyn.couple_movie.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import vladyslav.stasyshyn.couple_movie.model.WatchStatus;
import vladyslav.stasyshyn.couple_movie.repository.projection.FavoriteWithDetails;

import java.time.LocalDateTime;

public record FavoriteResponse(
        Long id,
        String imdbId,
        String title,
        String poster,
        String year,
        String genre,
        WatchStatus watchStatus,
        Double userRating,
        LocalDateTime createdAt,
        String imdbRating,
        String awards,
        @JsonInclude(JsonInclude.Include.NON_NULL) String originalTitle,
        /* F-10: movie, series ... from the catalogue. */
        @JsonInclude(JsonInclude.Include.NON_NULL) String type) {

    public static FavoriteResponse fromProjection(FavoriteWithDetails p) {
        WatchStatus status;
        try {
            status = p.getWatchStatus() != null ? WatchStatus.valueOf(p.getWatchStatus()) : WatchStatus.PLAN_TO_WATCH;
        } catch (IllegalArgumentException e) {
            status = WatchStatus.PLAN_TO_WATCH;
        }

        return new FavoriteResponse(
                p.getId(),
                p.getImdbId(),
                p.getTitle(),
                p.getPoster(),
                p.getYearVal(),
                p.getGenre(),
                status,
                p.getUserRating(),
                p.getCreatedAt(),
                p.getImdbRating(),
                p.getAwards(),
                null,
                p.getType());
    }

    /** F-13: this entry with the title in the user's language and the English one when they differ. */
    public FavoriteResponse withTitles(String title, String originalTitle) {
        return new FavoriteResponse(id, imdbId, title, poster, year, genre, watchStatus, userRating, createdAt,
                imdbRating, awards, originalTitle, type);
    }
}
