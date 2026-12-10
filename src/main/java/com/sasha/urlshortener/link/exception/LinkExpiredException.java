package com.sasha.urlshortener.link.exception;

public class LinkExpiredException extends RuntimeException {

    private final String code;

    public LinkExpiredException(String code) {
        super("Link has expired: " + code);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}