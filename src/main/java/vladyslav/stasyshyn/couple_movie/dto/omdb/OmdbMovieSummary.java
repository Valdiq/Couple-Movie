package vladyslav.stasyshyn.couple_movie.dto.omdb;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * @param originalTitle F-13: the English title when {@code title} is a translation (local results only), else null
 */
public record OmdbMovieSummary(
        @JsonProperty("Title") String title,
        @JsonProperty("Year") String year,
        @JsonProperty("imdbID") String imdbID,
        @JsonProperty("Type") String type,
        @JsonProperty("Poster") String poster,
        @JsonProperty("Genre") String genre,
        @JsonProperty("Awards") String awards,
        Double imdbRating,
        @JsonProperty("OriginalTitle") @JsonInclude(JsonInclude.Include.NON_NULL) String originalTitle) {

    public OmdbMovieSummary(String title, String year, String imdbID, String type, String poster, String genre,
                            String awards, Double imdbRating) {
        this(title, year, imdbID, type, poster, genre, awards, imdbRating, null);
    }
}
