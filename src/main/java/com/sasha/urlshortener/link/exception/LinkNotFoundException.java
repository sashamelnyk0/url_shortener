package com.sasha.urlshortener.link.exception;

public class LinkNotFoundException extends RuntimeException {

    private final String code;

    public LinkNotFoundException(String code) {
        super("Link not found: " + code);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}