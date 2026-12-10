package com.sasha.urlshortener.link.dto;

import java.time.Instant;

public record LinkInfoResponse(
        String shortCode,
        String longUrl,
        long clicks,
        Instant createdAt,
        Instant expiresAt
) { }