package com.sasha.urlshortener.link.service;

import com.sasha.urlshortener.link.*;
import com.sasha.urlshortener.link.dto.CreateLinkRequest;
import com.sasha.urlshortener.link.dto.CreateLinkResponse;
import com.sasha.urlshortener.link.dto.LinkInfoResponse;
import com.sasha.urlshortener.link.exception.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class LinkServiceTest {

    private static final String BASE_URL = "http://localhost:8080";
    private static final String LONG_URL = "https://github.com";
    private static final DataIntegrityViolationException DUPLICATE =
            new DataIntegrityViolationException("duplicate key");

    @Mock LinkRepository linkRepository;
    @Mock LinkClickRepository linkClickRepository;
    @Mock CodeGenerator codeGenerator;
    @Mock LinkMapper linkMapper;
    @Mock LinkCache linkCache;
    @Mock ClickCounter clickCounter;

    LinkService service;

    @BeforeEach
    void setUp() {
        service = new LinkService(linkRepository, linkClickRepository,
                codeGenerator, linkMapper, linkCache, clickCounter, BASE_URL);
    }

    private void saveReturnsTheSavedLink() {
        when(linkRepository.saveAndFlush(any(Link.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    private Link captureSavedLink() {
        ArgumentCaptor<Link> captor = ArgumentCaptor.forClass(Link.class);
        verify(linkRepository).saveAndFlush(captor.capture());
        return captor.getValue();
    }

    // ===================== create() =====================

    @Nested
    class Create {

        @Test
        void generatesCodeSavesLinkAndReturnsResponse() {
            var expected = new CreateLinkResponse("abc1234", BASE_URL + "/abc1234");
            when(codeGenerator.generate()).thenReturn("abc1234");
            saveReturnsTheSavedLink();
            when(linkMapper.toCreateResponse(any(Link.class), eq(BASE_URL))).thenReturn(expected);

            var response = service.create(new CreateLinkRequest(LONG_URL, null, null));

            assertThat(response).isEqualTo(expected);
            Link saved = captureSavedLink();
            assertThat(saved.getShortCode()).isEqualTo("abc1234");
            assertThat(saved.getOriginalUrl()).isEqualTo(LONG_URL);
        }

        @Test
        void retriesWithNewCodeWhenGeneratedCodeCollides() {
            when(codeGenerator.generate()).thenReturn("aaaaaaa", "bbbbbbb", "ccccccc");
            when(linkRepository.saveAndFlush(any(Link.class)))
                    .thenThrow(DUPLICATE)                                  // 1st attempt: collision
                    .thenThrow(DUPLICATE)                                  // 2nd attempt: collision
                    .thenAnswer(invocation -> invocation.getArgument(0));  // 3rd: success
            when(linkMapper.toCreateResponse(any(Link.class), anyString()))
                    .thenReturn(new CreateLinkResponse("ccccccc", BASE_URL + "/ccccccc"));

            var response = service.create(new CreateLinkRequest(LONG_URL, null, null));

            assertThat(response.shortCode()).isEqualTo("ccccccc");
            verify(codeGenerator, times(3)).generate();
            verify(linkRepository, times(3)).saveAndFlush(any(Link.class));
        }

        @Test
        void givesUpAfterFiveCollisions() {
            when(codeGenerator.generate()).thenReturn("aaaaaaa");
            when(linkRepository.saveAndFlush(any(Link.class))).thenThrow(DUPLICATE);

            assertThatThrownBy(() -> service.create(new CreateLinkRequest(LONG_URL, null, null)))
                    .isInstanceOf(IllegalStateException.class);

            verify(linkRepository, times(5)).saveAndFlush(any(Link.class));
            verifyNoInteractions(linkMapper);
        }

        @Test
        void usesCustomAliasInsteadOfGeneratedCode() {
            saveReturnsTheSavedLink();
            when(linkMapper.toCreateResponse(any(Link.class), eq(BASE_URL)))
                    .thenReturn(new CreateLinkResponse("my-link", BASE_URL + "/my-link"));

            service.create(new CreateLinkRequest(LONG_URL, "my-link", null));

            assertThat(captureSavedLink().getShortCode()).isEqualTo("my-link");
            verifyNoInteractions(codeGenerator);
        }

        @Test
        void throwsWhenCustomAliasIsAlreadyTaken() {
            when(linkRepository.saveAndFlush(any(Link.class))).thenThrow(DUPLICATE);

            assertThatThrownBy(() -> service.create(new CreateLinkRequest(LONG_URL, "my-link", null)))
                    .isInstanceOf(AliasAlreadyTakenException.class)
                    .hasMessageContaining("my-link");

            verify(linkRepository, times(1)).saveAndFlush(any(Link.class));
        }

        @ParameterizedTest
        @ValueSource(strings = {"api", "admin", "Admin", "ACTUATOR"})
        void rejectsReservedAliasesIgnoringCase(String alias) {
            assertThatThrownBy(() -> service.create(new CreateLinkRequest(LONG_URL, alias, null)))
                    .isInstanceOf(NotSupportedAliasException.class);

            verifyNoInteractions(linkRepository);
        }

        @Test
        void blankAliasIsTreatedAsNoAlias() {
            when(codeGenerator.generate()).thenReturn("abc1234");
            saveReturnsTheSavedLink();
            when(linkMapper.toCreateResponse(any(Link.class), eq(BASE_URL)))
                    .thenReturn(new CreateLinkResponse("abc1234", BASE_URL + "/abc1234"));

            service.create(new CreateLinkRequest(LONG_URL, "   ", null));

            assertThat(captureSavedLink().getShortCode()).isEqualTo("abc1234");
        }
        @Test
        void rejectsLinksToOwnDomain() {
            assertThatThrownBy(() -> service.create(
                    new CreateLinkRequest("http://localhost:8080/abc1234", null, null)))
                    .isInstanceOf(InvalidUrlException.class);

            verifyNoInteractions(linkRepository);
        }

        @Test
        void newLinkIsWrittenToCache() {
            when(codeGenerator.generate()).thenReturn("abc1234");
            saveReturnsTheSavedLink();
            when(linkMapper.toCreateResponse(any(Link.class), eq(BASE_URL)))
                    .thenReturn(new CreateLinkResponse("abc1234", BASE_URL + "/abc1234"));

            service.create(new CreateLinkRequest(LONG_URL, null, null));

            Link saved = captureSavedLink();
            verify(linkCache).put(saved);
        }
    }

    // ===================== resolve() =====================

    @Nested
    class Resolve {

        @Test
        void returnsOriginalUrl() {
            when(linkRepository.findByShortCode("abc1234"))
                    .thenReturn(Optional.of(new Link("abc1234", LONG_URL, null)));

            assertThat(service.resolve("abc1234")).isEqualTo(LONG_URL);
        }

        @Test
        void returnsOriginalUrlWhenExpiryIsInTheFuture() {
            when(linkRepository.findByShortCode("abc1234"))
                    .thenReturn(Optional.of(new Link("abc1234", LONG_URL, Instant.now().plusSeconds(3600))));

            assertThat(service.resolve("abc1234")).isEqualTo(LONG_URL);
        }

        @Test
        void throwsNotFoundForUnknownCode() {
            when(linkRepository.findByShortCode("nope123")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.resolve("nope123"))
                    .isInstanceOf(LinkNotFoundException.class)
                    .hasMessageContaining("nope123");
        }

        @Test
        void throwsExpiredForExpiredLink() {
            when(linkRepository.findByShortCode("old1234"))
                    .thenReturn(Optional.of(new Link("old1234", LONG_URL, Instant.now().minusSeconds(60))));

            assertThatThrownBy(() -> service.resolve("old1234"))
                    .isInstanceOf(LinkExpiredException.class);
        }

        @Test
        void cacheHitSkipsDatabase() {
            when(linkCache.get("abc1234")).thenReturn(Optional.of(LONG_URL));

            assertThat(service.resolve("abc1234")).isEqualTo(LONG_URL);

            verifyNoInteractions(linkRepository);
        }

        @Test
        void cacheMissLoadsFromDatabaseAndCachesIt() {
            var link = new Link("abc1234", LONG_URL, null);
            when(linkRepository.findByShortCode("abc1234")).thenReturn(Optional.of(link));

            service.resolve("abc1234");

            verify(linkCache).put(link);
        }

        @Test
        void expiredLinkIsNotCached() {
            when(linkRepository.findByShortCode("old1234"))
                    .thenReturn(Optional.of(new Link("old1234", LONG_URL, Instant.now().minusSeconds(60))));

            assertThatThrownBy(() -> service.resolve("old1234"))
                    .isInstanceOf(LinkExpiredException.class);

            verify(linkCache, never()).put(any());
        }
        @Test
        void redirectFromCacheIsCounted() {
            when(linkCache.get("abc1234")).thenReturn(Optional.of(LONG_URL));

            service.resolve("abc1234");

            verify(clickCounter).increment("abc1234");
        }

        @Test
        void redirectFromDatabaseIsCounted() {
            when(linkRepository.findByShortCode("abc1234"))
                    .thenReturn(Optional.of(new Link("abc1234", LONG_URL, null)));

            service.resolve("abc1234");

            verify(clickCounter).increment("abc1234");
        }

        @Test
        void unknownCodeIsNotCounted() {
            when(linkRepository.findByShortCode("nope123")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.resolve("nope123"))
                    .isInstanceOf(LinkNotFoundException.class);

            verify(clickCounter, never()).increment(any());
        }

        @Test
        void expiredLinkIsNotCounted() {
            when(linkRepository.findByShortCode("old1234"))
                    .thenReturn(Optional.of(new Link("old1234", LONG_URL, Instant.now().minusSeconds(60))));

            assertThatThrownBy(() -> service.resolve("old1234"))
                    .isInstanceOf(LinkExpiredException.class);

            verify(clickCounter, never()).increment(any());
        }
    }

    // ===================== getInfo() =====================

    @Nested
    class GetInfo {

        @Test
        void returnsZeroClicksWhenNoClickRowExists() {
            var link = new Link("abc1234", LONG_URL, null);
            var expected = new LinkInfoResponse("abc1234", LONG_URL, 0, link.getCreatedAt(), null);
            when(linkRepository.findByShortCode("abc1234")).thenReturn(Optional.of(link));
            when(linkClickRepository.findById("abc1234")).thenReturn(Optional.empty());
            when(linkMapper.toInfoResponse(link, 0L)).thenReturn(expected);

            assertThat(service.getInfo("abc1234")).isEqualTo(expected);
        }

        @Test
        void passesStoredClickCountToMapper() {
            var link = new Link("abc1234", LONG_URL, null);
            LinkClick clicks = mock(LinkClick.class);
            when(clicks.getClicks()).thenReturn(42L);
            when(linkRepository.findByShortCode("abc1234")).thenReturn(Optional.of(link));
            when(linkClickRepository.findById("abc1234")).thenReturn(Optional.of(clicks));

            service.getInfo("abc1234");

            verify(linkMapper).toInfoResponse(link, 42L);
        }

        @Test
        void throwsNotFoundAndDoesNotLookUpClicks() {
            when(linkRepository.findByShortCode("nope123")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.getInfo("nope123"))
                    .isInstanceOf(LinkNotFoundException.class);

            verifyNoInteractions(linkClickRepository);
        }

        @Test
        void addsPendingRedisClicksToStoredClicks() {
            var link = new Link("abc1234", LONG_URL, null);
            LinkClick stored = mock(LinkClick.class);
            when(stored.getClicks()).thenReturn(42L);
            when(linkRepository.findByShortCode("abc1234")).thenReturn(Optional.of(link));
            when(linkClickRepository.findById("abc1234")).thenReturn(Optional.of(stored));
            when(clickCounter.pending("abc1234")).thenReturn(5L);

            service.getInfo("abc1234");

            verify(linkMapper).toInfoResponse(link, 47L);
        }
    }
}