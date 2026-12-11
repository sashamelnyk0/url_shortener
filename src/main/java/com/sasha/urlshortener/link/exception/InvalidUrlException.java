package com.sasha.urlshortener.link.exception;

public class InvalidUrlException extends RuntimeException {

    private final String url;

    public InvalidUrlException(String url, String reason) {
        super("Invalid URL '" + url + "': " + reason);
        this.url = url;
    }

    public String getUrl() {
        return url;
    }
}