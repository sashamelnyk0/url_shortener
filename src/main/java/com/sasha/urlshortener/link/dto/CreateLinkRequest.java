package com.sasha.urlshortener.link.dto;

import com.sasha.urlshortener.common.validation.ValidUrl;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record CreateLinkRequest(

        @NotBlank
        @Size(max = 2048)
        @ValidUrl
        String longUrl,

        @Pattern(regexp = "^[a-zA-Z0-9_-]{3,16}$",
                message = "3-16 characters: letters, digits, - or _")
        String customAlias,

        @Future
        Instant expiresAt
) { }