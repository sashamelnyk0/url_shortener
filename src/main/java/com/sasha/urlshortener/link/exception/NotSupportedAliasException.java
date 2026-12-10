package com.sasha.urlshortener.link.exception;

public class NotSupportedAliasException extends RuntimeException {
    private final String alias;

    public NotSupportedAliasException(String alias) {
        super("Alias is reserved: " + alias);
        this.alias = alias;
    }

    public String getAlias() {
        return alias;
    }
}
