package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.InvalidAccessTokenException;
import com.udesax.identity_service.repository.UserRepository;
import io.jsonwebtoken.JwtException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AccessTokenValidationService {

    private final JwtService jwtService;
    private final UserRepository userRepository;
    private final AuthSessionService authSessionService;

    @Transactional(readOnly = true)
    public AuthenticatedSession validate(String rawAccessToken) {
        AccessTokenIdentity identity = parseIdentity(rawAccessToken);
        return validateState(identity);
    }

    @Transactional(readOnly = true)
    public AuthenticatedSession validateState(AccessTokenIdentity identity) {
        User user = requireActiveUser(identity, false);
        authSessionService.requireActive(identity.sid(), identity.sub());
        return new AuthenticatedSession(user.getId(), user.getRole(), identity.sid());
    }

    public AuthenticatedSession validateForUpdate(String rawAccessToken) {
        AccessTokenIdentity identity = parseIdentity(rawAccessToken);
        User user = requireActiveUser(identity, true);
        authSessionService.requireActiveForUpdate(identity.sid(), identity.sub());
        return new AuthenticatedSession(user.getId(), user.getRole(), identity.sid());
    }

    private User requireActiveUser(AccessTokenIdentity identity, boolean lockForUpdate) {
        User user = (lockForUpdate
                        ? userRepository.findByIdForUpdate(identity.sub())
                        : userRepository.findById(identity.sub()))
                .orElseThrow(InvalidAccessTokenException::new);
        if (user.getStatus() != AccountStatus.ACTIVE) {
            throw new InvalidAccessTokenException();
        }
        return user;
    }

    private AccessTokenIdentity parseIdentity(String rawAccessToken) {
        try {
            return jwtService.parseAccessToken(rawAccessToken);
        } catch (JwtException | IllegalArgumentException exception) {
            throw new InvalidAccessTokenException();
        }
    }
}
