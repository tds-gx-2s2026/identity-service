package com.udesax.identity_service.service;

import com.udesax.identity_service.dto.UpdateProfileRequest;
import com.udesax.identity_service.entity.EmailVerificationToken;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.EmailAlreadyExistsException;
import com.udesax.identity_service.exception.EmailVerificationTokenExpiredException;
import com.udesax.identity_service.exception.EmailVerificationTokenNotFoundException;
import com.udesax.identity_service.exception.InvalidEmailFormatException;
import com.udesax.identity_service.exception.InvalidPasswordException;
import com.udesax.identity_service.exception.InvalidProfileFieldException;
import com.udesax.identity_service.exception.InvalidRegistrationFieldException;
import com.udesax.identity_service.exception.InvalidUsernameFormatException;
import com.udesax.identity_service.exception.TermsNotAcceptedException;
import com.udesax.identity_service.exception.UsernameAlreadyExistsException;
import com.udesax.identity_service.exception.UserNotFoundException;
import com.udesax.identity_service.repository.EmailVerificationTokenRepository;
import com.udesax.identity_service.repository.UserRepository;
import com.udesax.identity_service.validation.UserProfileConstraints;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class UserService {

    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    private static final Pattern USERNAME_PATTERN = Pattern.compile(
            UserProfileConstraints.USERNAME_PATTERN);
    private static final Pattern PASSWORD_PATTERN = Pattern.compile("^(?=.*[A-Z])(?=.*\\d).{8,}$");

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailVerificationTokenRepository tokenRepository;
    private final VerificationEmailSender verificationEmailSender;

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
        String sanitizedUsername = sanitizePlainText(username);
        if (!USERNAME_PATTERN.matcher(sanitizedUsername).matches()) {
            throw new InvalidUsernameFormatException(sanitizedUsername);
        }
        if (!PASSWORD_PATTERN.matcher(rawPassword).matches()) {
            throw new InvalidPasswordException();
        }

        String normalizedEmail = email.toLowerCase();
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new EmailAlreadyExistsException(normalizedEmail);
        }
        if (userRepository.existsByUsernameIgnoreCase(sanitizedUsername)) {
            throw new UsernameAlreadyExistsException(sanitizedUsername);
        }

        User user = new User();
        user.setEmail(normalizedEmail);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setDisplayName(sanitizePlainText(displayName));
        user.setUsername(sanitizedUsername);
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

    public User updateProfile(UUID userId, UpdateProfileRequest request) {
        validateProfile(request);
        String sanitizedUsername = sanitizePlainText(request.username());

        User user = userRepository.findById(userId)
                .orElseThrow(UserNotFoundException::new);
        if (userRepository.existsByUsernameIgnoreCaseAndIdNot(sanitizedUsername, userId)) {
            throw new UsernameAlreadyExistsException(sanitizedUsername);
        }
        user.setUsername(sanitizedUsername);
        user.setDisplayName(sanitizePlainText(request.displayName()));
        user.setBio(sanitizePlainText(request.bio()));
        return userRepository.save(user);
    }

    private void validateProfile(UpdateProfileRequest request) {
        if (request == null) {
            throw new InvalidProfileFieldException("perfil", "es obligatorio");
        }
        if (request.username() == null || request.username().isBlank()) {
            throw new InvalidProfileFieldException("username", "es obligatorio");
        }
        if (!USERNAME_PATTERN.matcher(request.username()).matches()) {
            throw new InvalidUsernameFormatException(request.username());
        }
        if (request.bio() != null
                && HtmlUtils.htmlUnescape(request.bio()).length()
                        > UserProfileConstraints.BIO_MAX_LENGTH) {
            throw new InvalidProfileFieldException(
                    "bio", "no puede superar los 160 caracteres");
        }
    }

    private void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new InvalidRegistrationFieldException(field);
        }
    }

    private String sanitizePlainText(String value) {
        return value == null
                ? null
                : HtmlUtils.htmlEscape(
                        HtmlUtils.htmlUnescape(value), StandardCharsets.UTF_8.name());
    }
}
