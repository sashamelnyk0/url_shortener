package com.sasha.urlshortener.common;

import com.sasha.urlshortener.link.exception.AliasAlreadyTakenException;
import com.sasha.urlshortener.link.exception.LinkExpiredException;
import com.sasha.urlshortener.link.exception.LinkNotFoundException;
import com.sasha.urlshortener.link.exception.NotSupportedAliasException;
import com.sasha.urlshortener.ratelimit.RateLimitExceededException;
import com.sasha.urlshortener.ratelimit.RateLimiter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = GlobalExceptionHandlerTest.ThrowingController.class)
@Import(GlobalExceptionHandlerTest.ThrowingController.class)
class GlobalExceptionHandlerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    RateLimiter rateLimiter;

    @RestController
    @RequestMapping("/test")
    static class ThrowingController {
        @GetMapping("/not-found")   void notFound()   { throw new LinkNotFoundException("abc1234"); }
        @GetMapping("/expired")     void expired()    { throw new LinkExpiredException("abc1234"); }
        @GetMapping("/alias-taken") void aliasTaken() { throw new AliasAlreadyTakenException("my-link"); }
        @GetMapping("/reserved")    void reserved()   { throw new NotSupportedAliasException("admin"); }
        @GetMapping("/boom")        void boom()       { throw new IllegalStateException("secret internal details"); }
        @GetMapping("/rate-limited") void rateLimited() { throw new RateLimitExceededException(42); }

        @PostMapping("/validate")
        void validate(@Valid @RequestBody TestBody body) { }
    }

    record TestBody(@NotBlank String name, @Size(max = 3) String code) { }

    @Test
    void linkNotFoundBecomes404() throws Exception {
        mockMvc.perform(get("/test/not-found"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Link not found"))
                .andExpect(jsonPath("$.detail").value("Link not found: abc1234"));
    }

    @Test
    void linkExpiredBecomes410() throws Exception {
        mockMvc.perform(get("/test/expired"))
                .andExpect(status().isGone());
    }

    @Test
    void aliasTakenBecomes409() throws Exception {
        mockMvc.perform(get("/test/alias-taken"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("my-link")));
    }

    @Test
    void reservedAliasBecomes400() throws Exception {
        mockMvc.perform(get("/test/reserved"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unexpectedErrorBecomes500WithoutLeakingDetails() throws Exception {
        mockMvc.perform(get("/test/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail").value("Something went wrong. Please try again later."))
                .andExpect(content().string(not(containsString("secret"))));
    }

    @Test
    void validationErrorsListEachInvalidField() throws Exception {
        mockMvc.perform(post("/test/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "name": "", "code": "too-long" }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.errors.name").exists())
                .andExpect(jsonPath("$.errors.code").exists());
    }
    @Test
    void rateLimitBecomes429WithRetryAfterHeader() throws Exception {
        mockMvc.perform(get("/test/rate-limited"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "42"));
    }
}