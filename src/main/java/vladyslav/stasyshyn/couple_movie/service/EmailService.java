package vladyslav.stasyshyn.couple_movie.service;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailService {

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username}")
    private String fromEmail;

    @Value("${app.frontend.url}")
    private String frontendUrl;

    public void sendVerificationEmail(String to, String token) {
        try {
            String verificationUrl = frontendUrl + "/verify-email?token=" + token;
            send(to, "CoupleMovie - Verify your email", """
                    Welcome to CoupleMovie!
                    
                    Please click the link below to verify your email address:
                    %s
                    
                    Thank you!""".formatted(verificationUrl));
        } catch (Exception e) {
            log.error("Failed to send verification email to {}", to, e);
        }
    }

    public void sendPasswordResetEmail(String to, String token) {
        try {
            String resetUrl = frontendUrl + "/reset-password?token=" + token;
            send(to, "CoupleMovie - Password Reset Request", """
                    You have requested to reset your password.
                    
                    Please click the link below to set a new password:
                    %s
                    
                    If you did not request this, please ignore this email.""".formatted(resetUrl));
        } catch (Exception e) {
            log.error("Failed to send password reset email to {}", to, e);
        }
    }

    /** Sent when someone registers with an email that already has an account (IMP-03, D-10). */
    public void sendAccountExistsEmail(String to) {
        try {
            send(to, "CoupleMovie - You already have an account", """
                    Someone (hopefully you) tried to create a CoupleMovie account with this email address.

                    You already have an account. Sign in here: %s/login
                    Forgot your password? Reset it here: %s/forgot-password

                    If this was not you, you can ignore this email.""".formatted(frontendUrl, frontendUrl));
        } catch (Exception e) {
            log.error("Failed to send account-exists email", e);
        }
    }

    /**
     * R-27: a notification email (movie nights). The caller sends it off the request thread; a failure is
     * logged without the address and never reaches the caller.
     */
    public void sendNotificationEmail(String to, String subject, String text) {
        try {
            send(to, subject, text);
        } catch (Exception e) {
            log.warn("Failed to send a notification email: {}", e.getClass().getSimpleName());
        }
    }

    /** Sends the plain text and the same text in the app's look; the reader's mail app picks one. */
    private void send(String to, String subject, String text) throws MessagingException {
        MimeMessage message = mailSender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
        helper.setFrom(fromEmail);
        helper.setTo(to);
        helper.setSubject(subject);
        helper.setText(text, EmailLayout.html(subject.replaceFirst("^CoupleMovie - ", ""), text, frontendUrl));
        mailSender.send(message);
    }
}
