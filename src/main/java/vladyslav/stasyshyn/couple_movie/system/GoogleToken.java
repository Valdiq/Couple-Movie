package vladyslav.stasyshyn.couple_movie.system;

import com.google.auth.oauth2.GoogleCredentials;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;

/** Access token of the runtime service account (Cloud Run's own identity; no key file). */
@Component
public class GoogleToken {

    private GoogleCredentials credentials;

    public synchronized String get() throws IOException {
        if (credentials == null) {
            credentials = GoogleCredentials.getApplicationDefault()
                    .createScoped(List.of("https://www.googleapis.com/auth/cloud-platform"));
        }
        credentials.refreshIfExpired();
        return credentials.getAccessToken().getTokenValue();
    }
}
