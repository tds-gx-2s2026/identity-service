package com.udesax.identity_service.feedback;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

class FeedbackControllerTest {
    @Test
    void derivesOwnerFromAuthenticationAndReturnsOnlyReceipt() {
        var service = mock(FeedbackService.class);
        var controller = new FeedbackController(service);
        var owner = UUID.randomUUID();
        var request = new FeedbackRequest("Hola", "ios", "1");
        var row = new Feedback();
        row.setId(UUID.randomUUID());
        row.setCreatedAt(Instant.now());
        when(service.submit(owner, request)).thenReturn(row);
        var result = controller.submit(request, new UsernamePasswordAuthenticationToken(owner, "unused"));
        assertThat(result.id()).isEqualTo(row.getId());
        assertThat(result.createdAt()).isEqualTo(row.getCreatedAt());
        verify(service).submit(owner, request);
    }
}
