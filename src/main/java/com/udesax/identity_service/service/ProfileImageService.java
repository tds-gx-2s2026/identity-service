package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.InvalidImageException;
import com.udesax.identity_service.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ProfileImageService {
    private static final long AVATAR_MAX = 5L * 1024 * 1024;
    private static final long HEADER_MAX = 10L * 1024 * 1024;
    private static final byte[] PNG = {(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a};

    private final UserService userService;
    private final UserRepository userRepository;
    private final ImageStorage storage;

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
        storage.delete(user.getAvatarKey());
        user.setAvatarKey(null);
        return userRepository.save(user);
    }

    @Transactional
    public User deleteHeader(UUID userId) {
        User user = userService.activeUser(userId);
        storage.delete(user.getHeaderKey());
        user.setHeaderKey(null);
        return userRepository.save(user);
    }

    private User update(UUID userId, MultipartFile file, boolean avatar) {
        if (file == null || file.isEmpty()) throw new InvalidImageException("La imagen es obligatoria");
        long max = avatar ? AVATAR_MAX : HEADER_MAX;
        if (file.getSize() > max) throw new InvalidImageException("La imagen supera el tamaño permitido");
        User user = userService.activeUser(userId);
        String newKey;
        try (BufferedInputStream input = new BufferedInputStream(file.getInputStream())) {
            input.mark(8);
            byte[] header = input.readNBytes(8);
            input.reset();
            String extension = extension(header);
            newKey = storage.store(input, max, extension);
        } catch (IOException exception) {
            throw new InvalidImageException("No se pudo procesar la imagen");
        }
        String previous = avatar ? user.getAvatarKey() : user.getHeaderKey();
        if (avatar) user.setAvatarKey(newKey); else user.setHeaderKey(newKey);
        User saved = userRepository.save(user);
        storage.delete(previous);
        return saved;
    }

    private String extension(byte[] header) {
        if (header.length >= 8 && Arrays.equals(header, PNG)) return "png";
        if (header.length >= 3 && (header[0] & 0xff) == 0xff && (header[1] & 0xff) == 0xd8
                && (header[2] & 0xff) == 0xff) return "jpg";
        throw new InvalidImageException("Solo se aceptan imágenes JPG o PNG válidas");
    }
}
