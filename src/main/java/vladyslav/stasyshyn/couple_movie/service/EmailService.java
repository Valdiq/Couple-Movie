package vladyslav.stasyshyn.couple_movie.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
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
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromEmail);
            message.setTo(to);
            message.setSubject("CoupleMovie - Verify your email");

            String verificationUrl = frontendUrl + "/verify-email?token=" + token;

            message.setText("""
                    Welcome to CoupleMovie!
                    
                    Please click the link below to verify your email address:
                    %s
                    
                    Thank you!""".formatted(verificationUrl));

            mailSender.send(message);
        } catch (Exception e) {
            log.error("Failed to send verification email to {}", to, e);
        }
    }

    public void sendPasswordResetEmail(String to, String token) {
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromEmail);
            message.setTo(to);
            message.setSubject("CoupleMovie - Password Reset Request");

            String resetUrl = frontendUrl + "/reset-password?token=" + token;

            message.setText("""
                    You have requested to reset your password.
                    
                    Please click the link below to set a new password:
                    %s
                    
                    If you did not request this, please ignore this email.""".formatted(resetUrl));

            mailSender.send(message);
        } catch (Exception e) {
            log.error("Failed to send password reset email to {}", to, e);
        }
    }

    /** Sent when someone registers with an email that already has an account (IMP-03, D-10). */
    public void sendAccountExistsEmail(String to) {
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromEmail);
            message.setTo(to);
            message.setSubject("CoupleMovie - You already have an account");
            message.setText("""
                    Someone (hopefully you) tried to create a CoupleMovie account with this email address.

                    You already have an account. Sign in here: %s/login
                    Forgot your password? Reset it here: %s/forgot-password

                    If this was not you, you can ignore this email.""".formatted(frontendUrl, frontendUrl));
            mailSender.send(message);
        } catch (Exception e) {
            log.error("Failed to send account-exists email", e);
        }
    }

    /**
     * R-27: a plain-text notification email (movie nights). The caller sends it off the request thread; a failure is
     * logged without the address and never reaches the caller.
     */
    public void sendNotificationEmail(String to, String subject, String text) {
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromEmail);
            message.setTo(to);
            message.setSubject(subject);
            message.setText(text);
            mailSender.send(message);
        } catch (Exception e) {
            log.warn("Failed to send a notification email: {}", e.getClass().getSimpleName());
        }
    }
}
