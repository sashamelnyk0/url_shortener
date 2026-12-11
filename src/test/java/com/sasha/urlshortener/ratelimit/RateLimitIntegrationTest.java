package com.sasha.urlshortener.ratelimit;

import com.sasha.urlshortener.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "app.rate-limit.max-creates=3",
        "app.rate-limit.window=1h"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RateLimitIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    private ResultActions createFrom(String ip) throws Exception {
        return mockMvc.perform(post("/api/links")
                .with(request -> { request.setRemoteAddr(ip); return request; })
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        { "long_url": "https://github.com" }
                        """));
    }

    @Test
    void fourthCreateFromSameIpIsRejected() throws Exception {
        String ip = "10.0.0.1";

        createFrom(ip).andExpect(status().isCreated())
                .andExpect(header().string("X-RateLimit-Remaining", "2"));
        createFrom(ip).andExpect(status().isCreated());
        createFrom(ip).andExpect(status().isCreated())
                .andExpect(header().string("X-RateLimit-Remaining", "0"));

        createFrom(ip)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.title").value("Too many requests"));
    }

    @Test
    void eachIpHasItsOwnLimit() throws Exception {
        for (int i = 0; i < 3; i++) {
            createFrom("10.0.0.2").andExpect(status().isCreated());
        }
        createFrom("10.0.0.2").andExpect(status().isTooManyRequests());

        createFrom("10.0.0.3").andExpect(status().isCreated());
    }

    @Test
    void readsAreNotRateLimited() throws Exception {
        for (int i = 0; i < 10; i++) {
            mockMvc.perform(get("/doesNotExist")
                            .with(request -> { request.setRemoteAddr("10.0.0.4"); return request; }))
                    .andExpect(status().isNotFound());
        }
    }
}