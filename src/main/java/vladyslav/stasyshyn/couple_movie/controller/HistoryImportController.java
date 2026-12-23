package vladyslav.stasyshyn.couple_movie.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.ApiException;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.exception.UnauthorizedException;
import vladyslav.stasyshyn.couple_movie.history.HistoryImportProperties;
import vladyslav.stasyshyn.couple_movie.history.HistoryImportService;

import java.io.IOException;
import vladyslav.stasyshyn.couple_movie.interest.UsageEvents;
import vladyslav.stasyshyn.couple_movie.limits.PlanLimit;

import java.util.Map;
import java.util.UUID;

/**
 * F-04: import ratings, watched films and the watchlist from a Letterboxd or IMDb export. Upload a file to get a
 * preview (matched, ambiguous, not found), then confirm it with the picks for the ambiguous films.
 */
@RestController
@RequestMapping("/api/v1/import")
public class HistoryImportController {

    private final HistoryImportService service;
    private final HistoryImportProperties properties;
    private final UsageEvents events;

    public HistoryImportController(HistoryImportService service, HistoryImportProperties properties,
                                   UsageEvents events) {
        this.events = events;
        this.service = service;
        this.properties = properties;
    }

    /** Confirm body: entry id to the picked IMDb id, for ambiguous films only. */
    public record ConfirmRequest(Map<String, String> choices) {
    }

    @PostMapping(value = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public HistoryImportService.Preview preview(@AuthenticationPrincipal User user,
                                                @RequestParam(value = "file", required = false) MultipartFile file)
            throws IOException {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("IMPORT_EMPTY", "The file is empty.");
        }
        if (file.getSize() > properties.maxFileSize().toBytes()) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "IMPORT_FILE_TOO_LARGE",
                    "The file is too large. Upload at most 5 MB.");
        }
        return service.preview(user, file.getBytes(), file.getOriginalFilename());
    }

    @PostMapping("/{importId}/confirm")
    public HistoryImportService.Result confirm(@AuthenticationPrincipal User user, @PathVariable("importId") UUID id,
                                               @RequestBody(required = false) ConfirmRequest request) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        if (request != null && request.choices() != null && request.choices().size() > properties.maxRows()) {
            throw new BadRequestException("IMPORT_INVALID_CHOICE", "Too many picks.");
        }
        HistoryImportService.Result result = service.confirm(user, id, request == null ? null : request.choices());
        if (result.skippedByLimit() > 0) {
            events.limit(user, PlanLimit.FAVORITES);
        }
        return result;
    }
}
