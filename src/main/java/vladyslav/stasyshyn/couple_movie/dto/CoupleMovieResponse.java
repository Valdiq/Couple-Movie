package vladyslav.stasyshyn.couple_movie.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import vladyslav.stasyshyn.couple_movie.model.WatchStatus;
import vladyslav.stasyshyn.couple_movie.repository.projection.CoupleMovieWithDetails;

public record CoupleMovieResponse(
        Long id,
        String imdbId,
        String title,
        String poster,
        String year,
        String genre,
        WatchStatus watchStatus,
        Long addedByUserId,
        boolean userYouAdded,
        boolean partnerAdded,
        boolean isMatch,
        Double yourRating,
        Double partnerRating,
        String createdAt,
        Double imdbRating,
        String awards,
        @JsonInclude(JsonInclude.Include.NON_NULL) String originalTitle,
        /* F-10: movie, series ... from the catalogue. */
        @JsonInclude(JsonInclude.Include.NON_NULL) String type) {
    public static CoupleMovieResponse fromProjection(CoupleMovieWithDetails m) {
        WatchStatus watchStatusEnum = WatchStatus.WATCHLIST;
        if (m.getWatchStatus() != null) {
            try {
                watchStatusEnum = WatchStatus.valueOf(m.getWatchStatus());
            } catch (Exception e) {
            }
        }

        return new CoupleMovieResponse(
                m.getId(),
                m.getImdbId(),
                m.getTitle(),
                m.getPoster(),
                m.getYearVal(),
                m.getGenre(),
                watchStatusEnum,
                m.getAddedByUserId(),
                m.getUserYouAdded(),
                m.getPartnerAdded(),
                m.getIsMatch(),
                m.getYourRating(),
                m.getPartnerRating(),
                m.getCreatedAt() != null ? m.getCreatedAt().toString() : null,
                m.getImdbRating(),
                m.getAwards(),
                null,
                m.getType());
    }

    /** F-13: this entry with the title in the user's language and the English one when they differ. */
    public CoupleMovieResponse withTitles(String title, String originalTitle) {
        return new CoupleMovieResponse(id, imdbId, title, poster, year, genre, watchStatus, addedByUserId,
                userYouAdded, partnerAdded, isMatch, yourRating, partnerRating, createdAt, imdbRating, awards,
                originalTitle, type);
    }
}
