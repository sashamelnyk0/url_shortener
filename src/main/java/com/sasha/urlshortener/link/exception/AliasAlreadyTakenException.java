package com.sasha.urlshortener.link.exception;

public class AliasAlreadyTakenException extends RuntimeException {

    private final String alias;

    public AliasAlreadyTakenException(String alias) {
        super("Alias is already taken: " + alias);
        this.alias = alias;
    }

    public String getAlias() {
        return alias;
    }
}