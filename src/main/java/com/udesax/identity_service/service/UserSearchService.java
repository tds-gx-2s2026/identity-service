package com.udesax.identity_service.service;

import com.udesax.identity_service.dto.UserSearchPage;
import com.udesax.identity_service.dto.UserSearchResult;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.UserRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class UserSearchService {
    public static final int PAGE_SIZE = 20;

    // SQL no admite NOT IN (). Cuando el viewer no bloqueo a nadie se manda este
    // centinela, que no puede ser el id de ningun usuario real.
    private static final UUID NO_BLOCKS_SENTINEL = new UUID(0L, 0L);

    private final UserRepository users;
    private final SocialBlockClient social;

    public UserSearchService(UserRepository users, SocialBlockClient social) {
        this.users = users;
        this.social = social;
    }

    public UserSearchPage search(UUID viewerId, String rawQuery, String cursor) {
        String qBare = SearchQuery.normalize(rawQuery); // throws 400 if invalid
        int offset = SearchCursor.decodeOffset(cursor); // throws 400 if malformed
        String esc = SearchQuery.escapeLike(qBare);

        String contains = "%" + esc + "%";
        String exactHandle = "@" + qBare; // equality; handles carry no LIKE metacharacters
        String prefixHandle = "@" + esc + "%";
        String prefixName = esc + "%";

        // El set de bloqueos se pide despues de validar query y cursor: una busqueda
        // malformada no tiene por que molestar a social. Si social no responde, el
        // cliente tira 503 y la busqueda falla cerrada en vez de mostrar bloqueados.
        List<UUID> blockedIds = new ArrayList<>(social.blockedIdsFor(viewerId));
        blockedIds.add(NO_BLOCKS_SENTINEL);

        // Fetch PAGE_SIZE + 1 to detect whether a next page exists.
        List<User> rows =
                users.searchActive(contains, exactHandle, prefixHandle, prefixName, blockedIds, PAGE_SIZE + 1, offset);

        boolean hasMore = rows.size() > PAGE_SIZE;
        List<UserSearchResult> items =
                rows.stream().limit(PAGE_SIZE).map(UserSearchResult::from).toList();
        // Stop paginating at MAX_OFFSET so we never emit a cursor that decode rejects.
        boolean withinCap = offset + PAGE_SIZE <= SearchCursor.MAX_OFFSET;
        String nextCursor = (hasMore && withinCap) ? SearchCursor.encode(offset + PAGE_SIZE) : null;

        return new UserSearchPage(items, nextCursor);
    }
}
