package id.osprey.iamservice.application.notification;

/**
 * Port for sending notification messages (email, SMS, etc.).
 *
 * The email channel is abstracted so the implementation can vary by
 * environment: log-only in development, SMTP/SendGrid in production.
 * Implementations must not throw on transient failure; instead they log
 * and return false so the caller can decide whether to fail the request.
 */
public interface NotificationPort {

    /**
     * Sends an email message.
     *
     * @param to      recipient email address
     * @param subject email subject
     * @param body    email body (plain text or HTML, per implementation)
     * @return true if the message was accepted for delivery, false otherwise
     */
    boolean sendEmail(String to, String subject, String body);
}
