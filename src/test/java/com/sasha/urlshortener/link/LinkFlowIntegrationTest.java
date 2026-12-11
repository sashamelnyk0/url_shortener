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

import java.time.Instant;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "app.rate-limit.max-creates=1000")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LinkFlowIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    LinkRepository linkRepository;

    @Autowired
    StringRedisTemplate redis;

    private String createLink(String json) throws Exception {
        String body = mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.short_code");
    }

    @Test
    void createdLinkRedirectsToOriginalUrl() throws Exception {
        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "long_url": "https://github.com" }
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.short_code").isString())
                .andExpect(jsonPath("$.short_url").isString());

        String code = createLink("""
                { "long_url": "https://spring.io" }
                """);

        mockMvc.perform(get("/" + code))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://spring.io"));
    }

    @Test
    void customAliasWorksAndInfoEndpointReturnsDetails() throws Exception {
        String code = createLink("""
                { "long_url": "https://github.com", "custom_alias": "my-github" }
                """);

        mockMvc.perform(get("/api/links/" + code))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.short_code").value("my-github"))
                .andExpect(jsonPath("$.long_url").value("https://github.com"))
                .andExpect(jsonPath("$.clicks").value(0));
    }

    @Test
    void duplicateAliasReturns409() throws Exception {
        createLink("""
                { "long_url": "https://a.com", "custom_alias": "taken-alias" }
                """);

        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "long_url": "https://b.com", "custom_alias": "taken-alias" }
                                """))
                .andExpect(status().isConflict());
    }

    @Test
    void invalidUrlReturns400() throws Exception {
        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "long_url": "not-a-url" }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.longUrl").exists());
    }

    @Test
    void reservedAliasReturns400() throws Exception {
        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "long_url": "https://a.com", "custom_alias": "admin" }
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unknownCodeReturns404() throws Exception {
        mockMvc.perform(get("/doesNotExist"))
                .andExpect(status().isNotFound());
    }

    @Test
    void expiredLinkReturns410() throws Exception {
        linkRepository.saveAndFlush(new Link("expired-1", "https://github.com",
                Instant.now().minusSeconds(60)));

        mockMvc.perform(get("/expired-1"))
                .andExpect(status().isGone());
    }

    @Test
    void linkWithFutureExpiryStillRedirects() throws Exception {
        String code = createLink("""
                { "long_url": "https://github.com", "expires_at": "2099-01-01T00:00:00Z" }
                """);

        mockMvc.perform(get("/" + code))
                .andExpect(status().isFound());
    }

    @Test
    void pastExpiryDateIsRejected() throws Exception {
        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "long_url": "https://github.com", "expires_at": "2020-01-01T00:00:00Z" }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.expiresAt").exists());
    }

    @Test
    void urlWithSpaceReturns400Not500() throws Exception {
        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "long_url": "https://a b.com" }
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void javascriptUrlIsRejected() throws Exception {
        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "long_url": "javascript:alert(1)" }
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void linkToOwnDomainIsRejected() throws Exception {
        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "long_url": "http://localhost:8080/abc1234" }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid URL"));
    }

    @Test
    void malformedJsonReturns400() throws Exception {
        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ this is not json"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void badDateFormatReturns400() throws Exception {
        mockMvc.perform(post("/api/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "long_url": "https://github.com", "expires_at": "tomorrow" }
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createdLinkIsCachedWithTtl() throws Exception {
        String code = createLink("""
                { "long_url": "https://github.com" }
                """);

        assertThat(redis.opsForValue().get("link:" + code)).isEqualTo("https://github.com");
        assertThat(redis.getExpire("link:" + code)).isPositive();
    }

    @Test
    void redirectIsServedFromCacheEvenIfDatabaseRowIsGone() throws Exception {
        String code = createLink("""
                { "long_url": "https://github.com" }
                """);

        linkRepository.delete(linkRepository.findByShortCode(code).orElseThrow());

        mockMvc.perform(get("/" + code))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://github.com"));
    }
}