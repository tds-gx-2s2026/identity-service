package com.udesax.identity_service.dto;

import java.util.List;

public record AdminAuditPage(List<AdminAuditItem> items, int page, int size, long totalElements, int totalPages) {}
