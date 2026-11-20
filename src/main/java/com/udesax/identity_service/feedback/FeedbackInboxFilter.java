package com.udesax.identity_service.feedback;

import java.util.EnumSet;
import java.util.Set;

/** Filtros de la bandeja: OPEN es la principal (nuevos y leidos); los resueltos salen de ahi (#61, CA.2). */
public enum FeedbackInboxFilter {
    OPEN(EnumSet.of(FeedbackStatus.NEW, FeedbackStatus.READ)),
    RESOLVED(EnumSet.of(FeedbackStatus.RESOLVED)),
    ALL(EnumSet.allOf(FeedbackStatus.class));

    private final Set<FeedbackStatus> statuses;

    FeedbackInboxFilter(Set<FeedbackStatus> statuses) {
        this.statuses = statuses;
    }

    public Set<FeedbackStatus> statuses() {
        return statuses;
    }
}
