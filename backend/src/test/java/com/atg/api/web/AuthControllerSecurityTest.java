package com.atg.api.web;

import com.atg.api.config.JwtService;
import com.atg.api.model.User;
import com.atg.api.realtime.RealtimeHub;
import com.atg.api.repo.UserRepository;
import com.atg.api.service.PasswordResetService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AuthController.class)
class AuthControllerSecurityTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private JwtService jwt;

    @MockitoBean
    private UserRepository users;

    @MockitoBean
    private RealtimeHub realtime;

    @MockitoBean
    private PasswordResetService passwordResets;

    @MockitoBean
    private PasswordEncoder encoder;

    @Test
    void unauthenticatedLoginReachesTheAuthController() throws Exception {
        when(users.findByEmailIgnoreCase("missing@example.com")).thenReturn(Optional.empty());

        mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"missing@example.com","password":"example-password"}
                                """))
                .andExpect(status().isUnauthorized());

        verify(users).findByEmailIgnoreCase("missing@example.com");
    }

    @Test
    void unauthenticatedRegistrationReachesTheAuthController() throws Exception {
        when(users.save(any(User.class))).thenAnswer(invocation -> {
            User user = invocation.getArgument(0);
            user.setId(1L);
            return user;
        });

        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Example User","email":"new@example.com","phone":"0000000000","password":"example-password"}
                                """))
                .andExpect(status().isOk());

        verify(users).existsByEmailIgnoreCase("new@example.com");
    }
}
