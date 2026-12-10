package com.sasha.urlshortener.link;

import com.sasha.urlshortener.link.dto.CreateLinkRequest;
import com.sasha.urlshortener.link.dto.CreateLinkResponse;
import com.sasha.urlshortener.link.dto.LinkInfoResponse;
import com.sasha.urlshortener.link.service.LinkService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;

@RestController
@RequestMapping("/api/links")
public class LinkController {

    private final LinkService linkService;

    public LinkController(LinkService linkService) {
        this.linkService = linkService;
    }

    @PostMapping
    public ResponseEntity<CreateLinkResponse> create(@Valid @RequestBody CreateLinkRequest request) {
        CreateLinkResponse response = linkService.create(request);
        return ResponseEntity
                .created(URI.create(response.shortUrl()))
                .body(response);
    }

    @GetMapping("/{code}")
    public LinkInfoResponse getInfo(@PathVariable String code) {
        return linkService.getInfo(code);
    }
}