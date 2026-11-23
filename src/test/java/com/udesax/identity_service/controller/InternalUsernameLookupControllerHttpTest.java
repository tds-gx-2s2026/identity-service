package com.udesax.identity_service.controller;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.service.UserService;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@Tag("integration")
class InternalUsernameLookupControllerHttpTest {

    private static final String PATH = "/internal/users/by-usernames";

    @DynamicPropertySource
    static void internalApiKey(DynamicPropertyRegistry registry) {
        registry.add("internal.api-key", () -> "test-internal-key");
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UserService userService;

    @Test
    void conApiKeyDevuelveSoloIdYUsernameCanonico() throws Exception {
        UUID userId = UUID.randomUUID();
        User user = new User();
        user.setId(userId);
        user.setUsername("@Ana_h");
        user.setDisplayName("Ana");
        user.setEmail("privado@udesa.edu.ar");
        given(userService.activeUsersByUsernames(List.of("@ANA_H", "@noexiste")))
                .willReturn(List.of(user));

        mockMvc.perform(post(PATH)
                        .header("X-Internal-Api-Key", "test-internal-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usernames\":[\"@ANA_H\",\"@noexiste\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(userId.toString()))
                .andExpect(jsonPath("$[0].username").value("@Ana_h"))
                .andExpect(jsonPath("$[0].displayName").doesNotExist())
                .andExpect(jsonPath("$[0].email").doesNotExist());
    }

    @Test
    void sinApiKeyRespondeUnauthorizedSinConsultarUsuarios() throws Exception {
        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content("{\"usernames\":[\"@ana\"]}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(userService);
    }

    @Test
    void conApiKeyIncorrectaRespondeUnauthorizedSinConsultarUsuarios() throws Exception {
        mockMvc.perform(post(PATH)
                        .header("X-Internal-Api-Key", "otra-clave")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usernames\":[\"@ana\"]}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(userService);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{}",
                "{\"usernames\":null}",
                "{\"usernames\":[]}",
                "{\"usernames\":\"@ana\"}",
                "{\"usernames\":{\"a\":\"@ana\"}}",
                "{\"usernames\":[\"\"]}",
                "{\"usernames\":[\"  \"]}",
                "{\"usernames\":[null]}",
                "[\"@ana\"]",
                "no-es-json"
            })
    void bodyInvalidoRespondeBadRequestSinConsultarUsuarios(String body) throws Exception {
        mockMvc.perform(post(PATH)
                        .header("X-Internal-Api-Key", "test-internal-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(userService);
    }

    @Test
    void masDeDiezUsernamesRespondeBadRequest() throws Exception {
        String usernames = IntStream.range(0, 11)
                .mapToObj(index -> "\"@user" + index + "\"")
                .collect(Collectors.joining(","));
        mockMvc.perform(post(PATH)
                        .header("X-Internal-Api-Key", "test-internal-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usernames\":[" + usernames + "]}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(userService);
    }

    @Test
    void diezUsernamesEsElLimiteAceptado() throws Exception {
        List<String> usernames =
                IntStream.range(0, 10).mapToObj(index -> "@user" + index).toList();
        given(userService.activeUsersByUsernames(usernames)).willReturn(List.of());
        String body = usernames.stream().map(name -> "\"" + name + "\"").collect(Collectors.joining(","));

        mockMvc.perform(post(PATH)
                        .header("X-Internal-Api-Key", "test-internal-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usernames\":[" + body + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }
}
