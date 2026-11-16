package com.udesax.identity_service.feedback;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.UserRepository;
import com.udesax.identity_service.service.UserService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.server.ResponseStatusException;

class FeedbackServiceTest {
    final FeedbackRepository reports = mock(FeedbackRepository.class);
    final UserRepository users = mock(UserRepository.class);
    final UserService userService = mock(UserService.class);
    final Instant now = Instant.parse("2026-11-14T12:00:00Z");
    final FeedbackService service = new FeedbackService(reports, users, userService, Clock.fixed(now, ZoneOffset.UTC));
    final UUID id = UUID.randomUUID();

    @Test
    void savesTrimmedContentWithAuthenticatedOwnerAndServerTime() {
        when(users.findByIdForUpdate(id)).thenReturn(Optional.of(new User()));
        when(reports.save(any())).thenAnswer(a -> a.getArgument(0));
        var result = service.submit(id, new FeedbackRequest("  Hola  ", "ios", "1.0"));
        assertThat(result.getUserId()).isEqualTo(id);
        assertThat(result.getContent()).isEqualTo("Hola");
        assertThat(result.getId()).isNotNull();
        assertThat(result.getNextAttemptAt()).isEqualTo(now);
        assertThat(result.getCreatedAt()).isEqualTo(now);
        var ordered = inOrder(users, userService, reports);
        ordered.verify(users).findByIdForUpdate(id);
        ordered.verify(userService).activeUser(id);
        ordered.verify(reports).countByUserIdAndCreatedAtAfter(id, now.minusSeconds(3600));
    }

    @Test
    void rejectsThirdReportAfterAcquiringOwnerLock() {
        when(users.findByIdForUpdate(id)).thenReturn(Optional.of(new User()));
        when(reports.countByUserIdAndCreatedAtAfter(eq(id), any())).thenReturn(2L);
        assertThatThrownBy(() -> service.submit(id, new FeedbackRequest("Hola", "android", "1")))
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode().value()).isEqualTo(429));
        verify(reports, never()).save(any());
    }

    @Test
    void missingOwnerCannotSubmit() {
        when(users.findByIdForUpdate(id)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.submit(id, new FeedbackRequest("Hola", "ios", "1")))
                .isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(reports);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "\u2003", " \u2003\t\n"})
    void rejectsWhitespaceAfterNormalizationWithoutWritingOrUsingQuota(String content) {
        when(users.findByIdForUpdate(id)).thenReturn(Optional.of(new User()));
        assertThatThrownBy(() -> service.submit(id, new FeedbackRequest(content, "ios", "1")))
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode().value()).isEqualTo(400));
        verifyNoInteractions(reports);
    }
}
