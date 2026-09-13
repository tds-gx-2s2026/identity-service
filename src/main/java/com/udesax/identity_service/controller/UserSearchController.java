package com.udesax.identity_service.controller;

import com.udesax.identity_service.dto.UserSearchPage;
import com.udesax.identity_service.service.UserSearchService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/users")
public class UserSearchController {

  private final UserSearchService userSearchService;

  public UserSearchController(UserSearchService userSearchService) {
    this.userSearchService = userSearchService;
  }

  @GetMapping("/search")
  public UserSearchPage search(
      Authentication authentication, // enforces auth; viewer unused until block filtering (deferred)
      @RequestParam("q") String q,
      @RequestParam(value = "cursor", required = false) String cursor) {
    return userSearchService.search(q, cursor);
  }
}
