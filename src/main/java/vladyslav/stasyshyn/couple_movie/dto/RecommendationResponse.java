package vladyslav.stasyshyn.couple_movie.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import vladyslav.stasyshyn.couple_movie.entity.Movie;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class RecommendationResponse {
    private List<RecommendationGroup> groups;
    private String message;
    /** P5.2: stable id of {@code message} (NEED_FAVORITES, NEED_GROUP_MOVIES, PROFILE_FAILED, ALL_DISCOVERED, FAILED). */
    private String messageCode;

    public RecommendationResponse(List<RecommendationGroup> groups, String message) {
        this(groups, message, null);
    }

    /** No groups, only a message for the user; the frontend translates {@code messageCode}. */
    public static RecommendationResponse empty(String messageCode, String message) {
        return new RecommendationResponse(List.of(), message, messageCode);
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RecommendationGroup {
        private String reason;
        private List<Movie> movies;
        /** P5.2: the film the group is based on; the frontend builds the translated reason from it. */
        private String seedTitle;

        public RecommendationGroup(String reason, List<Movie> movies) {
            this(reason, movies, null);
        }
    }
}
