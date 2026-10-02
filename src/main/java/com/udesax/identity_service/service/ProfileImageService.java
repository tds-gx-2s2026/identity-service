package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.InvalidImageException;
import com.udesax.identity_service.repository.UserRepository;
import java.io.IOException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@RequiredArgsConstructor
public class ProfileImageService {
    private static final long AVATAR_MAX = 5L * 1024 * 1024;
    private static final long HEADER_MAX = 10L * 1024 * 1024;
    private final UserService userService;
    private final UserRepository userRepository;
    private final ImageStorage storage;
    private final ImageCleanup imageCleanup;

    @Transactional
    public User updateAvatar(UUID userId, MultipartFile file) {
        return update(userId, file, true);
    }

    @Transactional
    public User updateHeader(UUID userId, MultipartFile file) {
        return update(userId, file, false);
    }

    @Transactional
    public User deleteAvatar(UUID userId) {
        User user = userService.activeUser(userId);
        String previous = user.getAvatarKey();
        user.setAvatarKey(null);
        User saved = userRepository.save(user);
        imageCleanup.deleteAfterCommit(previous);
        return saved;
    }

    @Transactional
    public User deleteHeader(UUID userId) {
        User user = userService.activeUser(userId);
        String previous = user.getHeaderKey();
        user.setHeaderKey(null);
        User saved = userRepository.save(user);
        imageCleanup.deleteAfterCommit(previous);
        return saved;
    }

    private User update(UUID userId, MultipartFile file, boolean avatar) {
        if (file == null || file.isEmpty()) {
            throw new InvalidImageException("La imagen es obligatoria");
        }
        long max = avatar ? AVATAR_MAX : HEADER_MAX;
        if (file.getSize() > max) {
            throw new InvalidImageException("La imagen supera el tamaño permitido");
        }
        User user = userService.activeUser(userId);
        String newKey;
        try (var validationStream = file.getInputStream()) {
            String extension = ImageContentValidator.validate(validationStream, max);
            try (var storageStream = file.getInputStream()) {
                newKey = storage.store(storageStream, file.getSize(), max, extension);
                imageCleanup.deleteOnRollback(newKey);
            }
        } catch (IOException exception) {
            throw new InvalidImageException("No se pudo procesar la imagen");
        }
        String previous = avatar ? user.getAvatarKey() : user.getHeaderKey();
        if (avatar) {
            user.setAvatarKey(newKey);
        } else {
            user.setHeaderKey(newKey);
        }
        User saved = userRepository.save(user);
        imageCleanup.deleteAfterCommit(previous);
        return saved;
    }
}
