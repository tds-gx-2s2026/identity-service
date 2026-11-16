package com.udesax.identity_service.feedback;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.repository.UserRepository;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

@Tag("integration")
@SpringBootTest(properties = {"app.feedback.recipients="})
@AutoConfigureMockMvc
class FeedbackFlowIntegrationTest {
    @Autowired
    FeedbackService service;

    @Autowired
    FeedbackRepository reports;

    @Autowired
    UserRepository users;

    @Autowired
    MockMvc mvc;

    @Autowired
    PasswordEncoder encoder;

    @Test
    void httpRequiresSessionValidatesMetadataAndEnforcesLimit() throws Exception {
        mvc.perform(post("/users/me/feedback")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
        var user = new User();
        user.setEmail("feedback-http-" + UUID.randomUUID() + "@example.invalid");
        String handle = "fbh" + UUID.randomUUID().toString().substring(0, 8);
        user.setUsername("@" + handle);
        user.setUsernameNormalized(handle);
        user.setDisplayName("Feedback HTTP");
        user.setPasswordHash(encoder.encode("LocalTest123!"));
        user.setEmailVerified(true);
        user.setTermsAccepted(true);
        var owner = users.saveAndFlush(user).getId();
        var body = mvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                {"identifier":"%s","password":"LocalTest123!"}
                """.formatted(user.getEmail())))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String token = com.jayway.jsonpath.JsonPath.read(body, "$.accessToken");
        for (String whitespace : new String[] {"   ", "\u2003"}) {
            mvc.perform(post("/users/me/feedback")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                    {"content":"%s","platform":"ios","appVersion":"1.0"}
                    """.formatted(whitespace)))
                    .andExpect(status().isBadRequest());
        }
        for (int i = 0; i < 3; i++) {
            mvc.perform(post("/users/me/feedback")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                    {"content":"HTTP test","platform":"android","appVersion":"1.0"}
                    """))
                    .andExpect(i < 2 ? status().isCreated() : status().isTooManyRequests());
        }
        assertThat(reports.countByUserIdAndCreatedAtAfter(
                        owner, java.time.Instant.now().minusSeconds(3600)))
                .isEqualTo(2);
    }

    @Test
    void concurrentSubmissionsNeverExceedTwoAndPersistOutbox() throws Exception {
        var user = new User();
        user.setEmail("feedback-" + UUID.randomUUID() + "@example.invalid");
        user.setUsername("@fbtest");
        user.setUsernameNormalized("fbtest");
        user.setDisplayName("Feedback test");
        user.setPasswordHash("unused");
        user.setEmailVerified(true);
        user.setTermsAccepted(true);
        var owner = users.saveAndFlush(user).getId();
        var pool = Executors.newFixedThreadPool(6);
        var start = new CountDownLatch(1);
        try {
            var futures = new ArrayList<Future<Integer>>();
            for (int i = 0; i < 6; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        service.submit(owner, new FeedbackRequest(" Hello ", "ios", "1.0"));
                        return 201;
                    } catch (ResponseStatusException e) {
                        return e.getStatusCode().value();
                    }
                }));
            }
            start.countDown();
            var statuses = new ArrayList<Integer>();
            for (var f : futures) {
                statuses.add(f.get(20, TimeUnit.SECONDS));
            }
            assertThat(statuses).filteredOn(s -> s == 201).hasSize(2);
            assertThat(statuses).filteredOn(s -> s == 429).hasSize(4);
            var stored = reports.findAll().stream()
                    .filter(r -> owner.equals(r.getUserId()))
                    .toList();
            assertThat(stored).hasSize(2).allSatisfy(r -> {
                assertThat(r.getContent()).isEqualTo("Hello");
                assertThat(r.getSentAt()).isNull();
                assertThat(r.getNextAttemptAt()).isNotNull();
            });
            reports.deleteAll(stored);
        } finally {
            pool.shutdownNow();
            users.deleteById(owner);
        }
    }
}
