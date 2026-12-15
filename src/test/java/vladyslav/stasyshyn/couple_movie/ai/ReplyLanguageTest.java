package vladyslav.stasyshyn.couple_movie.ai;

import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/** P5.2: interface language to chat reply language. */
class ReplyLanguageTest {

    @Test
    void mapsEverySupportedInterfaceLanguageAndFallsBackToEnglish() {
        assertThat(ReplyLanguage.of(Locale.forLanguageTag("pl-PL")).englishName()).isEqualTo("Polish");
        assertThat(ReplyLanguage.of(Locale.forLanguageTag("uk")).englishName()).isEqualTo("Ukrainian");
        assertThat(ReplyLanguage.of(Locale.forLanguageTag("de-AT")).englishName()).isEqualTo("German");
        assertThat(ReplyLanguage.of(Locale.forLanguageTag("es")).englishName()).isEqualTo("Spanish");
        assertThat(ReplyLanguage.of(Locale.forLanguageTag("fr-CA")).englishName()).isEqualTo("French");
        assertThat(ReplyLanguage.of(Locale.forLanguageTag("pt-BR")).englishName()).isEqualTo("Brazilian Portuguese");
        assertThat(ReplyLanguage.of(Locale.forLanguageTag("it")).englishName()).isEqualTo("Italian");
        assertThat(ReplyLanguage.of(Locale.forLanguageTag("ja"))).isEqualTo(ReplyLanguage.ENGLISH);
        assertThat(ReplyLanguage.of(null)).isEqualTo(ReplyLanguage.ENGLISH);
    }

    @Test
    void theInstructionNamesTheLanguageAndKeepsFilmLinks() {
        String instruction = ReplyLanguage.of(Locale.GERMAN).instruction();
        assertThat(instruction).contains("Write your reply in German").contains("movie://IMDB_ID");
    }

    @Test
    void fixedRepliesAreTranslated() {
        ReplyLanguage pl = ReplyLanguage.of(Locale.forLanguageTag("pl"));
        assertThat(pl.offTopic()).isNotEqualTo(ChatPrompts.OFF_TOPIC_REPLY);
        assertThat(pl.blocked()).isNotEqualTo(ChatPrompts.BLOCKED_REPLY);
        assertThat(pl.empty()).isNotEqualTo(ChatPrompts.EMPTY_REPLY);
    }
}
