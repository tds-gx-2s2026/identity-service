package com.udesax.identity_service.service;

import com.udesax.identity_service.dto.UserSearchPage;
import com.udesax.identity_service.dto.UserSearchResult;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.UserRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class UserSearchService {
  public static final int PAGE_SIZE = 20;

  private final UserRepository users;

  public UserSearchService(UserRepository users) {
    this.users = users;
  }

  public UserSearchPage search(String rawQuery, String cursor) {
    String qBare = SearchQuery.normalize(rawQuery); // throws 400 if invalid
    int offset = SearchCursor.decodeOffset(cursor); // throws 400 if malformed
    String esc = SearchQuery.escapeLike(qBare);

    String contains = "%" + esc + "%";
    String exactHandle = "@" + qBare; // equality; handles carry no LIKE metacharacters
    String prefixHandle = "@" + esc + "%";
    String prefixName = esc + "%";

    // Centinela: todavia no hay set real de bloqueos (eso llega en la tarea 4
    // con SocialBlockClient); un UUID que ningun usuario puede tener evita el
    // NOT IN () vacio sin excluir a nadie.
    // Fetch PAGE_SIZE + 1 to detect whether a next page exists.
    List<User> rows =
        users.searchActive(
            contains,
            exactHandle,
            prefixHandle,
            prefixName,
            List.of(new UUID(0L, 0L)),
            PAGE_SIZE + 1,
            offset);

    boolean hasMore = rows.size() > PAGE_SIZE;
    List<UserSearchResult> items =
        rows.stream().limit(PAGE_SIZE).map(UserSearchResult::from).toList();
    // Stop paginating at MAX_OFFSET so we never emit a cursor that decode rejects.
    boolean withinCap = offset + PAGE_SIZE <= SearchCursor.MAX_OFFSET;
    String nextCursor = (hasMore && withinCap) ? SearchCursor.encode(offset + PAGE_SIZE) : null;

    return new UserSearchPage(items, nextCursor);
  }
}
