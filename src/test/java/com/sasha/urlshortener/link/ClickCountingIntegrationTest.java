package com.sasha.urlshortener.link;

import com.jayway.jsonpath.JsonPath;
import com.sasha.urlshortener.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "app.scheduling.enabled=false",
        "app.rate-limit.max-creates=1000"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ClickCountingIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ClickFlushJob flushJob;
    @Autowired LinkClickRepository linkClickRepository;
    @Autowired StringRedisTemplate redis;

    private String createLink(String longUrl) throws Exception {
        String body = mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"long_url\": \"" + longUrl + "\" }"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.short_code");
    }

    private void click(String code, int times) throws Exception {
        for (int i = 0; i < times; i++) {
            mockMvc.perform(get("/" + code)).andExpect(status().isFound());
        }
    }

    @Test
    void clicksAreCountedInRedisThenFlushedToDatabase() throws Exception {
        String code = createLink("https://github.com");

        click(code, 3);

        // Before flush: counts live only in Redis, but stats already show them
        assertThat(linkClickRepository.findById(code)).isEmpty();
        mockMvc.perform(get("/api/links/" + code))
                .andExpect(jsonPath("$.clicks").value(3));

        flushJob.flush();

        // After flush: counts are in Postgres, Redis pending is cleared
        assertThat(linkClickRepository.findById(code).orElseThrow().getClicks()).isEqualTo(3);
        assertThat(redis.opsForHash().get("clicks:pending", code)).isNull();
        mockMvc.perform(get("/api/links/" + code))
                .andExpect(jsonPath("$.clicks").value(3));

        // Second round: new clicks are ADDED to the stored total
        click(code, 2);
        flushJob.flush();

        assertThat(linkClickRepository.findById(code).orElseThrow().getClicks()).isEqualTo(5);
        mockMvc.perform(get("/api/links/" + code))
                .andExpect(jsonPath("$.clicks").value(5));
    }

    @Test
    void failedRedirectsAreNotCounted() throws Exception {
        mockMvc.perform(get("/doesNotExist")).andExpect(status().isNotFound());

        assertThat(redis.opsForHash().get("clicks:pending", "doesNotExist")).isNull();
    }

    @Test
    void flushWithNoClicksDoesNothing() {
        redis.delete("clicks:pending");

        flushJob.flush();
    }
}