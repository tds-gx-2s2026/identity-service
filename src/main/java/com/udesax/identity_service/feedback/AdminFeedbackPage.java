package com.udesax.identity_service.feedback;

import java.util.List;

public record AdminFeedbackPage(
        List<AdminFeedbackItem> items, int page, int size, long totalElements, int totalPages) {}
