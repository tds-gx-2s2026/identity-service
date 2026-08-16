package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.EmailAlreadyExistsException;
import com.udesax.identity_service.exception.InvalidEmailFormatException;
import com.udesax.identity_service.exception.UsernameAlreadyExistsException;
import com.udesax.identity_service.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

    public User register(String email, String rawPassword, String username, String displayName) {
        if (!EMAIL_PATTERN.matcher(email).matches()) {
            throw new InvalidEmailFormatException(email);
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

        return userRepository.save(user);

    }
}