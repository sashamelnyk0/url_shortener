package com.sasha.urlshortener.link;

import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class LinkMapperTest {

    private final LinkMapper mapper = Mappers.getMapper(LinkMapper.class);

    @Test
    void buildsShortUrlFromBaseUrlAndCode() {
        var link = new Link("abc1234", "https://github.com", null);

        var response = mapper.toCreateResponse(link, "http://localhost:8080");

        assertThat(response.shortCode()).isEqualTo("abc1234");
        assertThat(response.shortUrl()).isEqualTo("http://localhost:8080/abc1234");
    }

    @Test
    void mapsOriginalUrlToLongUrlAndAddsClicks() {
        var expiresAt = Instant.parse("2030-01-01T00:00:00Z");
        var link = new Link("abc1234", "https://github.com", expiresAt);

        var info = mapper.toInfoResponse(link, 42);

        assertThat(info.shortCode()).isEqualTo("abc1234");
        assertThat(info.longUrl()).isEqualTo("https://github.com");
        assertThat(info.clicks()).isEqualTo(42);
        assertThat(info.createdAt()).isEqualTo(link.getCreatedAt());
        assertThat(info.expiresAt()).isEqualTo(expiresAt);
    }
}