package vladyslav.stasyshyn.couple_movie.surprise;

import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;

import java.util.Map;

/**
 * R-08: no film fits the choices. {@code loosen} names the one choice that, dropped on its own, would find a film
 * (MOOD, LENGTH, ERA or SERVICES), or is null when no single choice is to blame.
 */
public class NoFilmsException extends ResourceNotFoundException {

    private final String loosen;

    public NoFilmsException(String loosen) {
        super("SURPRISE_NO_FILMS", loosen == null ? "No film fits these choices. Try fewer of them."
                : "No film fits these choices. Try loosening " + loosen.toLowerCase(java.util.Locale.ROOT) + ".");
        this.loosen = loosen;
    }

    public String loosen() {
        return loosen;
    }

    @Override
    public Map<String, Object> getProperties() {
        return loosen == null ? Map.of() : Map.of("loosen", loosen);
    }
}
