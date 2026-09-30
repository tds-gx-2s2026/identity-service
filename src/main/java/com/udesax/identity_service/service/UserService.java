package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.EmailVerificationToken;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.dto.UpdateProfileRequest;
import com.udesax.identity_service.exception.EmailAlreadyExistsException;
import com.udesax.identity_service.exception.EmailVerificationTokenExpiredException;
import com.udesax.identity_service.exception.EmailVerificationTokenNotFoundException;
import com.udesax.identity_service.exception.InvalidEmailFormatException;
import com.udesax.identity_service.exception.InvalidPasswordException;
import com.udesax.identity_service.exception.InvalidRegistrationFieldException;
import com.udesax.identity_service.exception.InvalidUsernameFormatException;
import com.udesax.identity_service.exception.InvalidCredentialsException;
import com.udesax.identity_service.exception.AccountSuspendedException;
import com.udesax.identity_service.exception.TermsNotAcceptedException;
import com.udesax.identity_service.exception.UsernameAlreadyExistsException;
import com.udesax.identity_service.exception.UserNotFoundException;
import com.udesax.identity_service.repository.EmailVerificationTokenRepository;
import com.udesax.identity_service.repository.UserRepository;
import com.udesax.identity_service.dto.UpdatePrivacyRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.util.HtmlUtils;
import java.time.Instant;
import java.util.UUID;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestTemplate;

@Service
@RequiredArgsConstructor
public class UserService {

    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    private static final Pattern USERNAME_PATTERN = Pattern.compile("^@[A-Za-z0-9_]{3,14}$");

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailVerificationTokenRepository tokenRepository;
    private final VerificationEmailSender verificationEmailSender;
    private final RefreshTokenService refreshTokenService;
    private final AuthSessionService authSessionService;
    private final ImageCleanup imageCleanup;
    private final RestTemplate restTemplate;

    @Value("${app.social-service.base-url}")
    private String socialServiceBaseUrl;

    @Value("${internal.api-key}")
    private String internalApiKey;

    public User register(String email, String rawPassword, String username, String displayName,
            boolean termsAccepted) {
        requireText(email, "email");
        requireText(rawPassword, "password");
        requireText(username, "username");
        requireText(displayName, "displayName");

        if (!termsAccepted) {
            throw new TermsNotAcceptedException();
        }
        if (!EMAIL_PATTERN.matcher(email).matches()) {
            throw new InvalidEmailFormatException(email);
        }
        if (!USERNAME_PATTERN.matcher(username).matches()) {
            throw new InvalidUsernameFormatException(username);
        }
        PasswordPolicy.validate(rawPassword);

        String normalizedEmail = email.toLowerCase();
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new EmailAlreadyExistsException(normalizedEmail);
        }

        String normalizedUsername = username.toLowerCase();

        if (userRepository.existsByUsernameNormalized(normalizedUsername)) {
            throw new UsernameAlreadyExistsException(username);
        }

        User user = new User();
        user.setEmail(normalizedEmail);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setDisplayName(displayName);
        user.setUsername(username);
        user.setUsernameNormalized(normalizedUsername);
        user.setTermsAccepted(true);
        user.setTermsAcceptedAt(Instant.now());

        User savedUser = userRepository.save(user);
        EmailVerificationToken verificationToken = EmailVerificationToken.create(
                savedUser, UUID.randomUUID().toString());
        tokenRepository.save(verificationToken);
        verificationEmailSender.sendVerificationToken(
                savedUser.getEmail(), verificationToken.getToken());
        return savedUser;
    }

    @Transactional
    public void verifyEmail(String tokenValue) {
        EmailVerificationToken token = tokenRepository.findByToken(tokenValue)
                .orElseThrow(EmailVerificationTokenNotFoundException::new);
        if (token.isUsed()) {
            throw new EmailVerificationTokenNotFoundException();
        }
        if (token.isExpired()) {
            throw new EmailVerificationTokenExpiredException();
        }

        token.getUser().setEmailVerified(true);
        token.markAsUsed();
        userRepository.save(token.getUser());
        tokenRepository.save(token);
    }

    public void resendVerification(String email) {
        String normalizedEmail = email.toLowerCase();
        User user = userRepository.findByEmail(normalizedEmail)
                .orElseThrow(UserNotFoundException::new);

        tokenRepository.findAllByUserAndUsedFalse(user).forEach(previousToken -> {
            previousToken.markAsUsed();
            tokenRepository.save(previousToken);
        });

        EmailVerificationToken newToken = EmailVerificationToken.create(
                user, UUID.randomUUID().toString());
        tokenRepository.save(newToken);
        verificationEmailSender.sendVerificationToken(user.getEmail(), newToken.getToken());
    }

    @Transactional
    public User updateProfile(UUID userId, UpdateProfileRequest request) {
        User user = activeUser(userId);
        String username = sanitize(request.username());
        if (!USERNAME_PATTERN.matcher(username).matches()) {
            throw new InvalidUsernameFormatException(username);
        }
        String normalized = username.toLowerCase();
        if (userRepository.existsByUsernameNormalizedAndIdNot(normalized, userId)) {
            throw new UsernameAlreadyExistsException(username);
        }
        user.setUsername(username);
        user.setUsernameNormalized(normalized);
        user.setDisplayName(sanitize(request.displayName()));
        user.setBio(sanitize(request.bio()));
        return userRepository.save(user);
    }

    @Transactional
    public User updatePrivacy(UUID userId, UpdatePrivacyRequest request) {
        User user = activeUser(userId);
        boolean nowPrivate = request.isPrivate();

        user.setPrivate(nowPrivate);
        User saved = userRepository.save(user);

        // Se propaga siempre que la cuenta quede publica, no solo en la
        // transicion privada -> publica: si la llamada post-commit falla, la
        // privacidad ya quedo persistida y el reintento del cliente llega con
        // la cuenta publica. Social acepta los pendientes de forma idempotente,
        // asi que repetirla con nada pendiente no cambia nada.
        if (!nowPrivate) {
            // Despues del commit, no dentro de la transaccion. El RestTemplate
            // compartido tiene read timeout: si social ya acepto los follows y
            // commiteo, pero la respuesta tarda mas que el timeout, el
            // ResourceAccessException haria rollback de este metodo y dejaria
            // la cuenta privada en identity con los follows aceptados en
            // social. Identity es dueño de la privacidad, asi que la
            // divergencia aceptable es la inversa: privacidad persistida y
            // pendientes sin aceptar en social.
            afterCommit(() -> acceptPendingFollows(userId));
        }

        return saved;
    }

    /**
     * Corre la accion una vez commiteada la transaccion. Sin transaccion activa
     * (tests unitarios, o una llamada fuera de un contexto transaccional) la
     * corre en linea: no hay commit que esperar.
     */
    private void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        action.run();
                    }
                });
    }

    private void acceptPendingFollows(UUID userId) {
        String url = socialServiceBaseUrl + "/internal/users/" + userId + "/accept-pending-follows";
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Internal-Api-Key", internalApiKey);
        restTemplate.postForEntity(url, new HttpEntity<>(headers), Void.class);
    }

    @Transactional
    public void deleteAccount(UUID userId, String password) {
        User user = activeUserForUpdate(userId);
        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }
        authSessionService.revokeAllForUser(userId);
        refreshTokenService.revokeAllForUser(userId);
        imageCleanup.deleteAfterCommit(user.getAvatarKey());
        imageCleanup.deleteAfterCommit(user.getHeaderKey());
        user.setStatus(AccountStatus.DELETED);
        user.setBio(null);
        user.setAvatarKey(null);
        user.setHeaderKey(null);
        userRepository.save(user);
    }

    public User activeUser(UUID userId) {
        User user = userRepository.findById(userId).orElseThrow(UserNotFoundException::new);
        requireActive(user);
        return user;
    }

    public List<User> activeUsers(List<UUID> userIds) {
        Map<UUID, User> activeUsersById = userRepository.findAllById(userIds).stream()
                .filter(user -> user.getStatus() == AccountStatus.ACTIVE)
                .collect(Collectors.toMap(User::getId, Function.identity()));
        return userIds.stream()
                .map(activeUsersById::get)
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    public User activeUserForUpdate(UUID userId) {
        User user = userRepository.findByIdForUpdate(userId).orElseThrow(UserNotFoundException::new);
        requireActive(user);
        return user;
    }

    @Transactional
    public User changeAccountStatus(UUID userId, AccountStatus newStatus) {
        User user = userRepository.findByIdForUpdate(userId).orElseThrow(UserNotFoundException::new);
        if (user.getStatus() == AccountStatus.ACTIVE && newStatus != AccountStatus.ACTIVE) {
            authSessionService.revokeAllForUser(userId);
            refreshTokenService.revokeAllForUser(userId);
        }
        user.setStatus(newStatus);
        return userRepository.save(user);
    }

    private void requireActive(User user) {
        if (user.getStatus() != AccountStatus.ACTIVE) {
            throw new AccountSuspendedException();
        }
    }

    private String sanitize(String value) {
        return value == null ? null : HtmlUtils.htmlEscape(HtmlUtils.htmlUnescape(value)).trim();
    }

    private void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new InvalidRegistrationFieldException(field);
        }
    }
}
