package com.atg.api.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SupportPageControllerTest {

    private final MockMvc mockMvc = MockMvcBuilders
            .standaloneSetup(new SupportPageController())
            .build();

    @Test
    void servesSupportPageWithPublicContact() throws Exception {
        mockMvc.perform(get("/support"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string(containsString("ATG App Support")))
                .andExpect(content().string(containsString("mailto:munyaradzi144@gmail.com")));
    }
}
