package com.sasha.urlshortener.link.dto;

public record CreateLinkResponse(
        String shortCode,
        String shortUrl
) { }