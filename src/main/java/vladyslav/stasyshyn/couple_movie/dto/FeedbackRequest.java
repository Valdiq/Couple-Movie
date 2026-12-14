package vladyslav.stasyshyn.couple_movie.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import vladyslav.stasyshyn.couple_movie.validation.InputBounds;

public record FeedbackRequest(
        @NotBlank(message = "Topic is required")
        @Size(max = InputBounds.MAX_FEEDBACK_TOPIC, message = "Topic must be at most 100 characters")
        String topic,

        @NotBlank(message = "Message is required")
        @Size(max = InputBounds.MAX_FEEDBACK_MESSAGE, message = "Message must be at most 5000 characters")
        String message
) {
}
