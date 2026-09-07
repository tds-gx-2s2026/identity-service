package com.udesax.identity_service.controller;

import com.udesax.identity_service.entity.AccountStatus;
import com.udesax.identity_service.entity.User;
import com.udesax.identity_service.exception.AccountSuspendedException;
import com.udesax.identity_service.exception.UserNotFoundException;
import com.udesax.identity_service.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class InternalUserControllerHttpTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UserService userService;

    @Test
    void getInternalUsersDevuelveIdEIsPrivate() throws Exception {
        UUID userId = UUID.randomUUID();
        User user = new User();
        user.setId(userId);
        user.setPrivate(true);
        given(userService.activeUser(userId)).willReturn(user);

        mockMvc.perform(get("/internal/users/{id}", userId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(userId.toString()))
                .andExpect(jsonPath("$.isPrivate").value(true));
    }

    @Test
    void getInternalUsersDevuelveIsPrivateFalsePorDefecto() throws Exception {
        UUID userId = UUID.randomUUID();
        User user = new User();
        user.setId(userId);
        given(userService.activeUser(userId)).willReturn(user);

        mockMvc.perform(get("/internal/users/{id}", userId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isPrivate").value(false));
    }

    @Test
    void getInternalUsersConUsuarioInexistente_devuelveBadRequest() throws Exception {
        UUID userId = UUID.randomUUID();
        given(userService.activeUser(userId)).willThrow(new UserNotFoundException());

        mockMvc.perform(get("/internal/users/{id}", userId))
                .andExpect(status().isBadRequest());
    }

    @Test
    void getInternalUsersConUsuarioSuspendido_devuelveForbidden() throws Exception {
        UUID userId = UUID.randomUUID();
        given(userService.activeUser(userId)).willThrow(new AccountSuspendedException());

        mockMvc.perform(get("/internal/users/{id}", userId))
                .andExpect(status().isForbidden());
    }
}