package com.udesax.identity_service.service;

import com.udesax.identity_service.dto.UpdatePrivacyRequest;
import com.udesax.identity_service.dto.UpdateProfileRequest;
import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.EmailVerificationToken;
import com.udesax.identity_service.entity.Role;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.AccountSuspendedException;
import com.udesax.identity_service.exception.EmailAlreadyExistsException;
import com.udesax.identity_service.exception.EmailVerificationTokenExpiredException;
import com.udesax.identity_service.exception.EmailVerificationTokenNotFoundException;
import com.udesax.identity_service.exception.InvalidCredentialsException;
import com.udesax.identity_service.exception.InvalidEmailFormatException;
import com.udesax.identity_service.exception.InvalidRegistrationFieldException;
import com.udesax.identity_service.exception.InvalidUsernameFormatException;
import com.udesax.identity_service.exception.TermsNotAcceptedException;
import com.udesax.identity_service.exception.UserNotFoundException;
import com.udesax.identity_service.exception.UsernameAlreadyExistsException;
import com.udesax.identity_service.repository.EmailVerificationTokenRepository;
import com.udesax.identity_service.repository.UserRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.HtmlUtils;

@Service
@RequiredArgsConstructor
public class UserService {

    // Package-private: el alta de administradores (#50) aplica las mismas reglas.
    static final Pattern EMAIL_PATTERN = Pattern.compile("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    static final Pattern USERNAME_PATTERN = Pattern.compile("^@[A-Za-z0-9_]{3,14}$");

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailVerificationTokenRepository tokenRepository;
    private final VerificationEmailSender verificationEmailSender;
    private final RefreshTokenService refreshTokenService;
    private final AuthSessionService authSessionService;
    private final ImageCleanup imageCleanup;

    public User register(String email, String rawPassword, String username, String displayName, boolean termsAccepted) {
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
        EmailVerificationToken verificationToken =
                EmailVerificationToken.create(savedUser, UUID.randomUUID().toString());
        tokenRepository.save(verificationToken);
        verificationEmailSender.sendVerificationToken(savedUser.getEmail(), verificationToken.getToken());
        return savedUser;
    }

    @Transactional
    public void verifyEmail(String tokenValue) {
        EmailVerificationToken token =
                tokenRepository.findByToken(tokenValue).orElseThrow(EmailVerificationTokenNotFoundException::new);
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
        // Una cuenta eliminada se trata como inexistente: no se le manda mail.
        User user = userRepository
                .findByEmail(normalizedEmail)
                .filter(candidate -> candidate.getStatus() != AccountStatus.DELETED)
                .orElseThrow(UserNotFoundException::new);

        tokenRepository.findAllByUserAndUsedFalse(user).forEach(previousToken -> {
            previousToken.markAsUsed();
            tokenRepository.save(previousToken);
        });

        EmailVerificationToken newToken =
                EmailVerificationToken.create(user, UUID.randomUUID().toString());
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
        boolean wasPrivate = user.isPrivate();
        boolean nowPrivate = request.isPrivate();

        if (nowPrivate) {
            user.setPrivate(true);
            user.setPendingFollowsSyncRequestedAt(null);
        } else if (wasPrivate) {
            user.setPrivate(false);
            user.setPendingFollowsSyncRequestedAt(Instant.now().truncatedTo(ChronoUnit.MICROS));
        }

        return userRepository.save(user);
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

    /**
     * Resuelve handles a cuentas ACTIVE en una sola consulta, case-insensitive vía
     * {@link UserIdentifier#normalizeUsername}. Los desconocidos o no activos se omiten.
     */
    public List<User> activeUsersByUsernames(List<String> usernames) {
        List<String> normalized = usernames.stream()
                .map(UserIdentifier::normalizeUsername)
                .distinct()
                .toList();
        return userRepository.findAllByUsernameNormalizedInAndStatus(normalized, AccountStatus.ACTIVE);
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

    /**
     * #133: social-service la llama al llegar al umbral de denuncias. Solo una
     * cuenta ACTIVE pasa a UNDER_REVIEW; changeAccountStatus revoca sus
     * sesiones y refresh tokens, y el Gateway corta el access token vigente en
     * el request siguiente (ADR 0003). Una cuenta ya en revision, suspendida o
     * eliminada queda como esta: es idempotente y no pisa un estado mas fuerte.
     *
     * <p>Solo aplica a Role.USER: un MODERATOR o SUPERADMIN en revision no
     * podria volver a entrar por adminLogin y nadie podria resolver su caso, asi
     * que cinco cuentas no alcanzan para sacar a un administrador. Las denuncias
     * contra ellos quedan igual en social-service para el backoffice.
     */
    @Transactional
    public void markUnderReview(UUID userId) {
        User user = userRepository.findByIdForUpdate(userId).orElseThrow(UserNotFoundException::new);
        if (user.getStatus() == AccountStatus.ACTIVE && user.getRole() == Role.USER) {
            changeAccountStatus(userId, AccountStatus.UNDER_REVIEW);
        }
    }

    /**
     * #56: social-service la llama al resolver el caso de denuncias de una
     * cuenta. Solo una cuenta UNDER_REVIEW vuelve a ACTIVE; cualquier otro
     * estado (incluida DELETED) queda como esta. Las sesiones que se revocaron
     * al entrar en revision no reviven: el usuario tiene que iniciar sesion de
     * nuevo.
     */
    @Transactional
    public void clearReview(UUID userId) {
        User user = userRepository.findByIdForUpdate(userId).orElseThrow(UserNotFoundException::new);
        if (user.getStatus() == AccountStatus.UNDER_REVIEW) {
            changeAccountStatus(userId, AccountStatus.ACTIVE);
        }
    }

    private void requireActive(User user) {
        if (user.getStatus() != AccountStatus.ACTIVE) {
            throw new AccountSuspendedException();
        }
    }

    private String sanitize(String value) {
        return value == null
                ? null
                : HtmlUtils.htmlEscape(HtmlUtils.htmlUnescape(value), "UTF-8").trim();
    }

    private void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new InvalidRegistrationFieldException(field);
        }
    }
}
