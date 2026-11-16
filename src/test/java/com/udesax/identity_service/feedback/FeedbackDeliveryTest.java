package com.udesax.identity_service.feedback;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

class FeedbackDeliveryTest {
    final FeedbackRepository reports = mock(FeedbackRepository.class);
    final JavaMailSender sender = mock(JavaMailSender.class);
    final Instant now = Instant.parse("2026-11-14T12:00:00Z");
    final Clock clock = Clock.fixed(now, ZoneOffset.UTC);

    Feedback report() {
        var r = new Feedback();
        r.setId(UUID.randomUUID());
        r.setUserId(UUID.randomUUID());
        r.setContent("No abre la foto");
        r.setPlatform("ios");
        r.setAppVersion("1.0");
        r.setCreatedAt(now);
        return r;
    }

    @Test
    void missingRecipientsDoesNotAttemptDelivery() {
        new FeedbackDelivery(reports, sender, clock, "", "sender@example.invalid").deliver();
        verifyNoInteractions(reports, sender);
    }

    @Test
    void invalidAddressFailsWithoutEchoingConfiguration() {
        assertThatThrownBy(() -> new FeedbackDelivery(reports, sender, clock, "bad\nemail", "sender@example.invalid"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid support email configuration");
    }

    @Test
    void sendsToExplicitRecipientsOnlyAndMarksSent() {
        var r = report();
        when(reports.lockPending(now)).thenReturn(List.of(r));
        new FeedbackDelivery(
                        reports,
                        sender,
                        clock,
                        "one@example.invalid,two@example.invalid,one@example.invalid",
                        "sender@example.invalid")
                .deliver();
        var c = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(sender).send(c.capture());
        assertThat(c.getValue().getFrom()).isEqualTo("sender@example.invalid");
        assertThat(c.getValue().getBcc()).containsExactly("one@example.invalid", "two@example.invalid");
        assertThat(c.getValue().getText())
                .contains(r.getContent(), r.getUserId().toString(), "ios", "1.0");
        assertThat(r.getSentAt()).isEqualTo(now);
        verify(reports).save(r);
    }

    @Test
    void failureRetainsReportAndRetriesWithBoundedBackoff() {
        var r = report();
        r.setAttempts(20);
        when(reports.lockPending(now)).thenReturn(List.of(r));
        doThrow(new MailSendException("private smtp error")).when(sender).send(any(SimpleMailMessage.class));
        new FeedbackDelivery(reports, sender, clock, "one@example.invalid", "sender@example.invalid").deliver();
        assertThat(r.getSentAt()).isNull();
        assertThat(r.getAttempts()).isEqualTo(20);
        assertThat(r.getNextAttemptAt()).isEqualTo(now.plusSeconds(900));
        verify(reports).save(r);
    }
}
