package com.udesax.identity_service.repository;

import com.udesax.identity_service.dto.UpdateProfileRequest;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.UsernameAlreadyExistsException;
import com.udesax.identity_service.service.UserService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Transactional
class UserProfilePersistenceTest {

    @Autowired private UserRepository userRepository;
    @Autowired private UserService userService;
    @Autowired private EntityManager entityManager;

    @Test
    void actualizaYRecuperaElPerfilSinModificarElEmail() {
        User user = persistUser("@ana123");
        String originalEmail = user.getEmail();

        userService.updateProfile(user.getId(), new UpdateProfileRequest(
                "@anita123", "<b>Ana</b>", "<".repeat(160)));
        userRepository.flush();
        entityManager.clear();

        User recoveredUser = userRepository.findById(user.getId()).orElseThrow();
        assertThat(recoveredUser.getUsername()).isEqualTo("@anita123");
        assertThat(recoveredUser.getDisplayName()).isEqualTo("&lt;b&gt;Ana&lt;/b&gt;");
        assertThat(recoveredUser.getBio()).isEqualTo("&lt;".repeat(160));
        assertThat(recoveredUser.getEmail()).isEqualTo(originalEmail);
    }

    @Test
    void rechazaUsernameDeOtroUsuarioSinDiferenciarMayusculas() {
        persistUser("@ana123");
        User beto = persistUser("@beto123");

        assertThatThrownBy(() -> userService.updateProfile(beto.getId(),
                new UpdateProfileRequest("@ANA123", "Beto", "Bio")))
                .isInstanceOf(UsernameAlreadyExistsException.class);

        entityManager.clear();
        assertThat(userRepository.findById(beto.getId()).orElseThrow().getUsername())
                .isEqualTo("@beto123");
    }

    @Test
    void permiteCambiarMayusculasDelUsernameDelMismoUsuario() {
        User user = persistUser("@Ana123");

        userService.updateProfile(user.getId(),
                new UpdateProfileRequest("@ANA123", "Ana", "Bio"));
        userRepository.flush();
        entityManager.clear();

        assertThat(userRepository.findById(user.getId()).orElseThrow().getUsername())
                .isEqualTo("@ANA123");
    }

    private User persistUser(String username) {
        String uniqueValue = UUID.randomUUID().toString();
        User user = new User();
        user.setEmail(uniqueValue + "@udesa.edu.ar");
        user.setPasswordHash("hash-simulado");
        user.setUsername(username);
        user.setTermsAccepted(true);
        user.setTermsAcceptedAt(Instant.now());
        return userRepository.saveAndFlush(user);
    }
}
