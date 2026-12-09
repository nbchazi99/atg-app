package com.atg.api.web;

import com.atg.api.config.JwtService;
import com.atg.api.repo.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PrivacyPolicyController.class)
class PrivacyPolicyControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private UserRepository users;

    @Test
    void privacyPolicyIsPublicHtml() throws Exception {
        mvc.perform(get("/privacy-policy"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/html"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("ATG Privacy Policy")));
    }

    @Test
    void unrelatedApiRoutesStillRequireAuthentication() throws Exception {
        mvc.perform(get("/api/home"))
                .andExpect(status().isUnauthorized());
    }
}
