package com.sasha.urlshortener.link;

import jakarta.persistence.*;

@Entity
@Table(name = "link_clicks")
public class LinkClick {

    @Id
    @Column(name = "short_code", length = 16)
    private String shortCode;

    @Column(name = "clicks", nullable = false)
    private long clicks;

    protected LinkClick() { }

    public String getShortCode() { return shortCode; }
    public long getClicks() { return clicks; }
}