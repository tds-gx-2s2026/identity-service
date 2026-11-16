package com.udesax.identity_service.feedback;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

class FeedbackRequestTest {
    @Test
    void rejectsEmptyLongAndInvalidMetadata() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var v = factory.getValidator();
            assertThat(v.validate(new FeedbackRequest("   ", "ios", "1.0"))).isNotEmpty();
            assertThat(v.validate(new FeedbackRequest("x".repeat(501), "ios", "1.0")))
                    .isNotEmpty();
            assertThat(v.validate(new FeedbackRequest("hello", "web", "1.0"))).isNotEmpty();
            assertThat(v.validate(new FeedbackRequest("hello", "ios", "1.0\nHeader")))
                    .isNotEmpty();
            assertThat(v.validate(new FeedbackRequest("hello", "android", "1.0.0")))
                    .isEmpty();
        }
    }
}
