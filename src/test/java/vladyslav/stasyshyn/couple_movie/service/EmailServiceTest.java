package vladyslav.stasyshyn.couple_movie.service;

import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

class EmailServiceTest {

    private final JavaMailSenderImpl sender = spy(new JavaMailSenderImpl());
    private final EmailService service = new EmailService(sender);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "fromEmail", "app@example.com");
        ReflectionTestUtils.setField(service, "frontendUrl", "https://app.example");
        doNothing().when(sender).send(any(MimeMessage.class));
    }

    @Test
    void sendsThePlainTextAndTheSameTextInTheAppsLook() throws Exception {
        service.sendVerificationEmail("ann@example.com", "abc123");

        MimeMessage mail = sent();
        assertThat(mail.getSubject()).isEqualTo("CoupleMovie - Verify your email");
        assertThat(mail.getAllRecipients()).extracting(Object::toString).containsExactly("ann@example.com");
        String raw = raw(mail);
        assertThat(raw).contains("text/plain", "text/html", "Welcome to CoupleMovie!");
        assertThat(raw).contains("href=\"https://app.example/verify-email?token=abc123\"");
    }

    @Test
    void escapesNamesAndLinksOnlyToTheApp() {
        String html = EmailLayout.html("Movie night planned", """
                <b>Ann</b> & co planned a movie night with you.
                Group: https://evil.example/x

                Open it:
                https://app.example/Couple?night=1&x="onclick""", "https://app.example");

        assertThat(html).contains("&lt;b&gt;Ann&lt;/b&gt; &amp; co").doesNotContain("<b>");
        assertThat(html).doesNotContain("href=\"https://evil.example");
        assertThat(html).contains("href=\"https://app.example/Couple?night=1&amp;x=&quot;onclick\"");
    }

    @Test
    void keepsOtherAlphabetsReadable() throws Exception {
        service.sendNotificationEmail("ann@example.com", "Запрошення на кіновечір", "Олена запрошує вас.");

        assertThat(sent().getSubject()).isEqualTo("Запрошення на кіновечір");
        assertThat(EmailLayout.html("Запрошення", "Олена", "https://app.example")).contains("Запрошення", "Олена");
    }

    private MimeMessage sent() {
        ArgumentCaptor<MimeMessage> mail = ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender).send(mail.capture());
        return mail.getValue();
    }

    private static String raw(MimeMessage mail) throws Exception {
        mail.saveChanges();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        mail.writeTo(out);
        // Quoted-printable: soft line breaks off and "=3D" back to "=".
        return out.toString(StandardCharsets.UTF_8).replace("=\r\n", "").replace("=3D", "=");
    }
}
