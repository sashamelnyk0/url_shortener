package com.sasha.urlshortener.link;

import com.sasha.urlshortener.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration.class)
class LinkRepositoryTest {

    @Autowired
    LinkRepository repository;

    @Test
    void savesAndFindsLinkByShortCode() {
        repository.saveAndFlush(new Link("abc1234", "https://github.com", null));

        var found = repository.findByShortCode("abc1234");

        assertThat(found).isPresent();
        assertThat(found.get().getOriginalUrl()).isEqualTo("https://github.com");
        assertThat(found.get().getId()).isNotNull();
    }

    @Test
    void rejectsDuplicateShortCode() {
        repository.saveAndFlush(new Link("dup0001", "https://a.com", null));

        assertThatThrownBy(() ->
                repository.saveAndFlush(new Link("dup0001", "https://b.com", null)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void linkWithPastExpiryIsExpired() {
        var link = new Link("exp0001", "https://a.com", Instant.now().minusSeconds(60));

        assertThat(link.isExpired(Instant.now())).isTrue();
    }
}