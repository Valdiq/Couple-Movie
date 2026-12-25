package vladyslav.stasyshyn.couple_movie.safety;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** The owner's on/off switch for the AI chat, kept in the database so every server follows it at once. */
@Component
@RequiredArgsConstructor
public class AiChatSwitch {

    private final JdbcTemplate jdbc;

    public boolean isOn() {
        return !jdbc.queryForList("SELECT ai_chat_on FROM app_switches", Boolean.class).contains(false);
    }

    public void set(boolean on) {
        jdbc.update("INSERT INTO app_switches (id, ai_chat_on) VALUES (1, ?) "
                + "ON CONFLICT (id) DO UPDATE SET ai_chat_on = excluded.ai_chat_on", on);
    }
}
