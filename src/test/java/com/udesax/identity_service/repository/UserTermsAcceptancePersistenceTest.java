package com.udesax.identity_service.repository;

import com.udesax.identity_service.entity.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class UserTermsAcceptancePersistenceTest {

    @Autowired
    private UserRepository userRepository;

    @Test
    void guardaYRecuperaLaAceptacionDeTerminosYSuFecha() {
        String uniqueValue = UUID.randomUUID().toString();
        Instant acceptedAt = Instant.now();

        User user = new User();
        user.setEmail(uniqueValue + "@udesa.edu.ar");
        user.setPasswordHash("hash-simulado");
        user.setUsername("@" + uniqueValue.substring(9, 17));
        user.setTermsAccepted(true);
        user.setTermsAcceptedAt(acceptedAt);
        user.setUsername("@" + uniqueValue.substring(9, 17));
        user.setUsernameNormalized(("@" + uniqueValue.substring(9, 17)).toLowerCase());

        User savedUser = userRepository.saveAndFlush(user);
        User recoveredUser = userRepository.findById(savedUser.getId()).orElseThrow();

        assertThat(recoveredUser.isTermsAccepted()).isTrue();
        assertThat(recoveredUser.getTermsAcceptedAt()).isEqualTo(acceptedAt);
    }
}
