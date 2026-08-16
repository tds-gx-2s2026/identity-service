package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.EmailVerificationToken;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.EmailAlreadyExistsException;
import com.udesax.identity_service.exception.EmailVerificationTokenExpiredException;
import com.udesax.identity_service.exception.EmailVerificationTokenNotFoundException;
import com.udesax.identity_service.exception.InvalidEmailFormatException;
import com.udesax.identity_service.exception.InvalidPasswordException;
import com.udesax.identity_service.exception.InvalidRegistrationFieldException;
import com.udesax.identity_service.exception.InvalidUsernameFormatException;
import com.udesax.identity_service.exception.TermsNotAcceptedException;
import com.udesax.identity_service.exception.UsernameAlreadyExistsException;
import com.udesax.identity_service.exception.UserNotFoundException;
import com.udesax.identity_service.repository.EmailVerificationTokenRepository;
import com.udesax.identity_service.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class UserService {

    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    private static final Pattern USERNAME_PATTERN = Pattern.compile("^@[A-Za-z0-9_]{3,14}$");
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
        if (!USERNAME_PATTERN.matcher(username).matches()) {
            throw new InvalidUsernameFormatException(username);
        }
        if (!PASSWORD_PATTERN.matcher(rawPassword).matches()) {
            throw new InvalidPasswordException();
        }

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

    private void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new InvalidRegistrationFieldException(field);
        }
    }
}
