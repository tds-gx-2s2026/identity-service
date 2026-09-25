package com.udesax.identity_service.service;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.EmailVerificationTokenRepository;
import com.udesax.identity_service.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.PropertySourcesPlaceholderConfigurer;
import org.springframework.mock.env.MockPropertySource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.web.client.RestTemplate;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class ImageCleanupTransactionTest {

    private AnnotationConfigApplicationContext context;
    private List<String> events;
    private ProfileImageService profileImageService;
    private UserService userService;
    private UserRepository userRepository;
    private PasswordEncoder passwordEncoder;

    @Configuration
    @EnableTransactionManagement
    static class TestConfig {

        @Bean
        static PropertySourcesPlaceholderConfigurer propertySourcesPlaceholderConfigurer() {
            return new PropertySourcesPlaceholderConfigurer();
        }

        @Bean
        List<String> events() {
            return new ArrayList<>();
        }

        @Bean
        PlatformTransactionManager transactionManager(List<String> events) {
            return new FakeTransactionManager(events);
        }

        @Bean
        ImageStorage imageStorage(List<String> events) {
            ImageStorage storage = mock(ImageStorage.class);
            doAnswer(inv -> {
                String key = inv.getArgument(0, String.class);
                events.add("delete:" + key);
                return null;
            }).when(storage).delete(anyString());

            try {
                when(storage.store(any(InputStream.class), anyLong(), anyLong(), anyString()))
                        .thenAnswer(inv -> {
                            events.add("store");
                            return "new.png";
                        });
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            return storage;
        }

        @Bean
        ImageCleanup imageCleanup(ImageStorage imageStorage) {
            return new ImageCleanup(imageStorage);
        }

        @Bean
        UserRepository userRepository() {
            return mock(UserRepository.class);
        }

        @Bean
        PasswordEncoder passwordEncoder() {
            return mock(PasswordEncoder.class);
        }

        @Bean
        EmailVerificationTokenRepository tokenRepository() {
            return mock(EmailVerificationTokenRepository.class);
        }

        @Bean
        VerificationEmailSender verificationEmailSender() {
            return mock(VerificationEmailSender.class);
        }

        @Bean
        RefreshTokenService refreshTokenService() {
            return mock(RefreshTokenService.class);
        }

        @Bean
        AuthSessionService authSessionService() {
            return mock(AuthSessionService.class);
        }

        @Bean
        RestTemplate restTemplate() {
            return mock(RestTemplate.class);
        }

        @Bean
        UserService userService(
                UserRepository userRepository,
                PasswordEncoder passwordEncoder,
                EmailVerificationTokenRepository tokenRepository,
                VerificationEmailSender verificationEmailSender,
                RefreshTokenService refreshTokenService,
                AuthSessionService authSessionService,
                ImageCleanup imageCleanup,
                RestTemplate restTemplate) {
            return new UserService(
                    userRepository, passwordEncoder, tokenRepository, verificationEmailSender,
                    refreshTokenService, authSessionService, imageCleanup, restTemplate);
        }

        @Bean
        ProfileImageService profileImageService(
                UserService userService,
                UserRepository userRepository,
                ImageStorage imageStorage,
                ImageCleanup imageCleanup) {
            return new ProfileImageService(userService, userRepository, imageStorage, imageCleanup);
        }
    }

    static class FakeTransactionManager extends AbstractPlatformTransactionManager {
        private final List<String> events;

        FakeTransactionManager(List<String> events) {
            this.events = events;
            setTransactionSynchronization(SYNCHRONIZATION_ALWAYS);
        }

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            events.add("begin");
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            events.add("commit");
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
            events.add("rollback");
        }
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        context = new AnnotationConfigApplicationContext();
        MockPropertySource propertySource = new MockPropertySource()
                .withProperty("app.social-service.base-url", "http://localhost:8001")
                .withProperty("internal.api-key", "test-key");
        context.getEnvironment().getPropertySources().addFirst(propertySource);
        context.register(TestConfig.class);
        context.refresh();

        events = context.getBean("events", List.class);
        profileImageService = context.getBean(ProfileImageService.class);
        userService = context.getBean(UserService.class);
        userRepository = context.getBean(UserRepository.class);
        passwordEncoder = context.getBean(PasswordEncoder.class);
    }

    @AfterEach
    void tearDown() {
        if (context != null) {
            context.close();
        }
    }

    @Test
    void eliminarAvatarBorraDespuesDelCommit() {
        UUID userId = UUID.randomUUID();
        User user = new User();
        user.setId(userId);
        user.setStatus(AccountStatus.ACTIVE);
        user.setAvatarKey("old.png");

        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(userRepository.save(user)).thenReturn(user);

        profileImageService.deleteAvatar(userId);

        assertThat(events).endsWith("commit", "delete:old.png");
    }

    @Test
    void reemplazarAvatarBorraElAnteriorDespuesDelCommitYConservaElNuevo() throws Exception {
        UUID userId = UUID.randomUUID();
        User user = new User();
        user.setId(userId);
        user.setStatus(AccountStatus.ACTIVE);
        user.setAvatarKey("old.png");

        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(userRepository.save(user)).thenReturn(user);

        byte[] png = image("png");
        MockMultipartFile file = new MockMultipartFile("file", "avatar.png", "image/png", png);

        profileImageService.updateAvatar(userId, file);

        int commitIndex = events.indexOf("commit");
        assertThat(commitIndex).isGreaterThanOrEqualTo(0);
        List<String> afterCommit = events.subList(commitIndex + 1, events.size());
        assertThat(afterCommit).contains("delete:old.png");
        assertThat(events).noneMatch(e -> e.startsWith("delete:new"));
    }

    @Test
    void eliminarCuentaConFotosBorraAmbasDespuesDelCommit() {
        UUID userId = UUID.randomUUID();
        User user = new User();
        user.setId(userId);
        user.setStatus(AccountStatus.ACTIVE);
        user.setPasswordHash("hashed_password");
        user.setAvatarKey("avatar.png");
        user.setHeaderKey("header.jpg");

        when(userRepository.findByIdForUpdate(userId)).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("password123", "hashed_password")).thenReturn(true);
        when(userRepository.save(user)).thenReturn(user);

        userService.deleteAccount(userId, "password123");

        int commitIndex = events.indexOf("commit");
        assertThat(commitIndex).isGreaterThanOrEqualTo(0);
        List<String> afterCommit = events.subList(commitIndex + 1, events.size());
        assertThat(afterCommit).contains("delete:avatar.png", "delete:header.jpg");
    }

    private byte[] image(String format) throws Exception {
        BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, format, output);
        return output.toByteArray();
    }
}
