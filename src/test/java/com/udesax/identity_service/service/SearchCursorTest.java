package com.udesax.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class SearchCursorTest {
    @Test
    void roundTripsAnOffset() {
        String c = SearchCursor.encode(40);
        assertThat(SearchCursor.decodeOffset(c)).isEqualTo(40);
    }

    @Test
    void nullOrBlankCursorMeansOffsetZero() {
        assertThat(SearchCursor.decodeOffset(null)).isZero();
        assertThat(SearchCursor.decodeOffset("  ")).isZero();
    }

    @Test
    void rejectsMalformedCursor() {
        assertThatThrownBy(() -> SearchCursor.decodeOffset("!!notbase64!!"))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void rejectsOffsetBeyondTheCap() {
        String tooDeep = SearchCursor.encode(SearchCursor.MAX_OFFSET + 1);
        assertThatThrownBy(() -> SearchCursor.decodeOffset(tooDeep)).isInstanceOf(ResponseStatusException.class);
    }
}
