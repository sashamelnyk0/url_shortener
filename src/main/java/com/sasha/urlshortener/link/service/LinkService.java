package com.sasha.urlshortener.link.service;

import com.sasha.urlshortener.link.*;
import com.sasha.urlshortener.link.dto.CreateLinkRequest;
import com.sasha.urlshortener.link.dto.CreateLinkResponse;
import com.sasha.urlshortener.link.dto.LinkInfoResponse;
import com.sasha.urlshortener.link.exception.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

@Service
public class LinkService {

    private static final Logger log = LoggerFactory.getLogger(LinkService.class);

    private static final int MAX_GENERATION_ATTEMPTS = 5;

    private static final Set<String> RESERVED_ALIASES = Set.of(
            "api", "admin", "actuator", "health", "metrics",
            "login", "logout", "register", "swagger", "v1", "v2"
    );

    private final LinkRepository linkRepository;
    private final LinkClickRepository linkClickRepository;
    private final CodeGenerator codeGenerator;
    private final LinkMapper linkMapper;
    private final String baseUrl;
    private final String ownHost;
    private final LinkCache linkCache;
    private final ClickCounter clickCounter;

    public LinkService(LinkRepository linkRepository,
                       LinkClickRepository linkClickRepository,
                       CodeGenerator codeGenerator,
                       LinkMapper linkMapper,
                       LinkCache linkCache,
                       ClickCounter clickCounter,
                       @Value("${app.base-url}") String baseUrl) {
        this.linkRepository = linkRepository;
        this.linkClickRepository = linkClickRepository;
        this.codeGenerator = codeGenerator;
        this.linkMapper = linkMapper;
        this.linkCache = linkCache;
        this.clickCounter = clickCounter;
        this.baseUrl = baseUrl;
        this.ownHost = URI.create(baseUrl).getHost();
    }

    // ===================== CREATE =====================

    public CreateLinkResponse create(CreateLinkRequest request) {
        rejectOwnDomain(request.longUrl());

        Link saved = StringUtils.hasText(request.customAlias())
                ? createWithAlias(request)
                : createWithGeneratedCode(request);

        linkCache.put(saved);

        return linkMapper.toCreateResponse(saved, baseUrl);
    }

    private void rejectOwnDomain(String longUrl) {
        String host = URI.create(longUrl).getHost();
        if (host != null && host.equalsIgnoreCase(ownHost)) {
            throw new InvalidUrlException(longUrl, "cannot point to this service itself");
        }
    }

    private Link createWithAlias(CreateLinkRequest request) {
        String alias = request.customAlias();

        if (RESERVED_ALIASES.contains(alias.toLowerCase(Locale.ROOT))) {
            throw new NotSupportedAliasException(alias);
        }

        try {
            return linkRepository.saveAndFlush(
                    new Link(alias, request.longUrl(), request.expiresAt()));
        } catch (DataIntegrityViolationException e) {
            throw new AliasAlreadyTakenException(alias);
        }
    }

    private Link createWithGeneratedCode(CreateLinkRequest request) {
        for (int attempt = 1; attempt <= MAX_GENERATION_ATTEMPTS; attempt++) {
            String code = codeGenerator.generate();
            try {
                return linkRepository.saveAndFlush(
                        new Link(code, request.longUrl(), request.expiresAt()));
            } catch (DataIntegrityViolationException e) {
                // Collision: extremely rare with 3.5 trillion codes, just try another one
                log.warn("Short code collision on attempt {}: {}", attempt, code);
            }
        }
        throw new IllegalStateException(
                "Could not generate a unique short code after " + MAX_GENERATION_ATTEMPTS + " attempts");
    }

    // ===================== REDIRECT =====================

    public String resolve(String code) {
        String url = linkCache.get(code)
                .orElseGet(() -> loadFromDatabase(code));

        clickCounter.increment(code);
        return url;
    }

    private String loadFromDatabase(String code) {
        Link link = findLink(code);
        if (link.isExpired(Instant.now())) {
            throw new LinkExpiredException(code);
        }
        linkCache.put(link);
        return link.getOriginalUrl();
    }
    // ===================== STATS =====================

    @Transactional(readOnly = true)
    public LinkInfoResponse getInfo(String code) {
        Link link = findLink(code);

        long stored = linkClickRepository.findById(code)
                .map(LinkClick::getClicks)
                .orElse(0L);
        long pending = clickCounter.pending(code);

        return linkMapper.toInfoResponse(link, stored + pending);
    }

    // ===================== HELPERS =====================

    private Link findLink(String code) {
        return linkRepository.findByShortCode(code)
                .orElseThrow(() -> new LinkNotFoundException(code));
    }
}