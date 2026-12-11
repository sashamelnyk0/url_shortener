package com.sasha.urlshortener.common.validation;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class UrlValidatorTest {

    private final UrlValidator validator = new UrlValidator();

    @ParameterizedTest
    @ValueSource(strings = {
            "https://github.com",
            "http://example.com",
            "HTTPS://GITHUB.COM",
            "https://example.com/very/long/path?q=1&x=2#section",
            "https://sub.domain.example.co.uk:8443/path"
    })
    void acceptsValidHttpUrls(String url) {
        assertThat(validator.isValid(url, null)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "not-a-url",
            "github.com",                 // no scheme
            "https://",                   // no host
            "https://a b.com",            // space -> the bug that caused a 500
            "javascript:alert(1)",        // XSS attempt
            "ftp://files.example.com",    // wrong scheme
            "file:///etc/passwd",         // wrong scheme, no host
            "data:text/html,<h1>hi</h1>"
    })
    void rejectsInvalidUrls(String url) {
        assertThat(validator.isValid(url, null)).isFalse();
    }

    @ParameterizedTest
    @NullSource
    void nullIsLeftToNotBlank(String url) {
        assertThat(validator.isValid(url, null)).isTrue();
    }
}