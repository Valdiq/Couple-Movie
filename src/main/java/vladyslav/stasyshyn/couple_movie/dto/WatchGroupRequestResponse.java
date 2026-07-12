package vladyslav.stasyshyn.couple_movie.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WatchGroupRequestResponse {
    private Long id;
    private Long userId;
    private String username;
    private String groupName;
    private LocalDateTime createdAt;
}
