package vladyslav.stasyshyn.couple_movie.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import vladyslav.stasyshyn.couple_movie.model.WatchStatus;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WatchGroupResponse {
    private Long id;
    private String name;
    private String groupKey;
    private Long ownerId;
    private List<MemberDto> members;
    private List<GroupMovieDto> movies;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MemberDto {
        private Long userId;
        private String username;
        private String avatarUrl;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MemberRatingDto {
        private String username;
        private Double rating;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class GroupMovieDto {
        private Long id;
        private String imdbId;
        private String title;
        private String poster;
        private String year;
        private String genre;
        private Long addedByUserId;
        private WatchStatus watchStatus;
        private List<Long> matchedUserIds;
        private Double myRating;
        private List<MemberRatingDto> ratings;
        private Double imdbRating;
        private String awards;
    }
}
