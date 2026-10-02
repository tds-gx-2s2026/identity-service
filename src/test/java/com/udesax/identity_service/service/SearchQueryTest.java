package com.udesax.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class SearchQueryTest {
    @Test
    void trimsStripsLeadingAtAndLowercases() {
        assertThat(SearchQuery.normalize("  @Ana ")).isEqualTo("ana");
        assertThat(SearchQuery.normalize("JuanP")).isEqualTo("juanp");
    }

    @Test
    void reTrimsWhitespaceExposedAfterStrippingAt() {
        assertThat(SearchQuery.normalize("@ ana")).isEqualTo("ana");
    }

    @Test
    void rejectsEmptyOrTooLong() {
        assertThatThrownBy(() -> SearchQuery.normalize("   ")).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> SearchQuery.normalize("a".repeat(51))).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void escapesLikeWildcards() {
        assertThat(SearchQuery.escapeLike("50%_off\\")).isEqualTo("50\\%\\_off\\\\");
    }
}
