package com.udesax.identity_service.dto;

import java.util.List;

public record UserSearchPage(List<UserSearchResult> items, String nextCursor) {}
