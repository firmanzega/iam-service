package id.osprey.iamservice.infrastructure.notification;

import id.osprey.iamservice.application.notification.NotificationPort;
import org.springframework.stereotype.Component;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Notification channel adapter for email.
 *
 * Current implementation is log-only: the verification/reset token is
 * written to the application log instead of being sent by SMTP. This is
 * intentional for development and UAT; the real SMTP/SendGrid implementation
 * can be swapped in here without changing the domain or use cases
 * (NotificationPort abstraction).
 *
 * When SMTP is enabled, this adapter should use JavaMailSender with
 * configuration from environment variables (SMTP_HOST, SMTP_PORT, etc.).
 */
@Component
public class SmtpNotificationAdapter implements NotificationPort {

    private static final Logger log = LoggerFactory.getLogger(SmtpNotificationAdapter.class);

    @Override
    public boolean sendEmail(String to, String subject, String body) {
        // Log-only: token is visible in the log for development/UAT testing.
        // In production, replace with actual SMTP/SendGrid delivery.
        log.info("NOTIFICATION EMAIL (log-only, not sent): to={}, subject={}, body={}",
                to, subject, body);
        return true;
    }
}
