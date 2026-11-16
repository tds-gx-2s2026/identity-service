package com.udesax.identity_service.feedback;

import com.udesax.identity_service.repository.UserRepository;
import com.udesax.identity_service.service.UserService;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class FeedbackService {
    private final FeedbackRepository reports;
    private final UserRepository users;
    private final UserService userService;
    private final Clock feedbackClock;

    @Transactional
    public Feedback submit(UUID userId, FeedbackRequest request) {
        users.findByIdForUpdate(userId).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        userService.activeUser(userId);
        var content = request.content() == null ? "" : request.content().strip();
        if (content.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El texto del reporte es obligatorio");
        }
        var now = feedbackClock.instant();
        if (reports.countByUserIdAndCreatedAtAfter(userId, now.minus(1, ChronoUnit.HOURS)) >= 2) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Máximo dos reportes por hora");
        }
        var report = new Feedback();
        report.setId(UUID.randomUUID());
        report.setUserId(userId);
        report.setContent(content);
        report.setPlatform(request.platform());
        report.setAppVersion(request.appVersion());
        report.setCreatedAt(now);
        report.setNextAttemptAt(now);
        return reports.save(report);
    }
}
