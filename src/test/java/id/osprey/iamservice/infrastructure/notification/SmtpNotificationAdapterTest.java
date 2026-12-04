package id.osprey.iamservice.infrastructure.notification;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class SmtpNotificationAdapterTest {

    @Test
    void sendEmail_logOnly_returnsTrue() {
        SmtpNotificationAdapter adapter = new SmtpNotificationAdapter();
        assertTrue(adapter.sendEmail("alice@example.com", "Subject", "Body"));
    }
}
