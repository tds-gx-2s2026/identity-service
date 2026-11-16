package com.udesax.identity_service.feedback;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FeedbackDelivery {
    private static final Logger log = LoggerFactory.getLogger(FeedbackDelivery.class);
    private final FeedbackRepository reports;
    private final JavaMailSender sender;
    private final Clock clock;
    private final String[] recipients;
    private final String from;

    public FeedbackDelivery(
            FeedbackRepository reports,
            JavaMailSender sender,
            Clock feedbackClock,
            @Value("${app.feedback.recipients:}") String recipients,
            @Value("${spring.mail.username:no-reply@udesa-x.local}") String from) {
        this.reports = reports;
        this.sender = sender;
        this.clock = feedbackClock;
        this.from = from;
        this.recipients = Arrays.stream(recipients.split(","))
                .map(String::strip)
                .filter(s -> !s.isEmpty())
                .distinct()
                .toArray(String[]::new);
        for (String address : this.recipients) {
            try {
                new jakarta.mail.internet.InternetAddress(address, true).validate();
            } catch (jakarta.mail.internet.AddressException ex) {
                throw new IllegalArgumentException("Invalid support email configuration");
            }
        }
    }

    @Scheduled(fixedDelayString = "${app.feedback.delivery-interval-ms:30000}")
    @Transactional
    public void deliver() {
        if (recipients.length == 0) {
            return;
        }
        var now = clock.instant();
        for (var report : reports.lockPending(now)) {
            try {
                var message = new SimpleMailMessage();
                message.setFrom(from);
                message.setBcc(recipients);
                message.setSubject("UdeSA-X · Feedback " + report.getId());
                message.setText("Reporte: " + report.getId() + "\nUsuario: " + report.getUserId()
                        + "\nFecha: " + report.getCreatedAt() + "\nPlataforma: " + report.getPlatform()
                        + "\nVersión: " + report.getAppVersion() + "\n\n" + report.getContent());
                sender.send(message);
                report.setSentAt(now);
            } catch (org.springframework.mail.MailException error) {
                log.warn("Feedback email delivery failed; retry scheduled");
                report.setAttempts(Math.min(20, report.getAttempts() + 1));
                report.setNextAttemptAt(now.plus(
                        Math.min(900, 30L << Math.min(5, report.getAttempts() - 1)), ChronoUnit.SECONDS));
            }
            reports.save(report);
        }
    }
}
