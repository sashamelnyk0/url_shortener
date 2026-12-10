package com.sasha.urlshortener.link;

import com.sasha.urlshortener.link.dto.CreateLinkResponse;
import com.sasha.urlshortener.link.dto.LinkInfoResponse;
import org.mapstruct.Context;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper
public interface LinkMapper {

    @Mapping(target = "shortUrl",
            expression = "java(baseUrl + \"/\" + link.getShortCode())")
    CreateLinkResponse toCreateResponse(Link link, @Context String baseUrl);

    @Mapping(target = "longUrl", source = "link.originalUrl")
    @Mapping(target = "clicks",  source = "clicks")
    @Mapping(target = "shortCode", source = "link.shortCode")
    @Mapping(target = "createdAt", source = "link.createdAt")
    @Mapping(target = "expiresAt", source = "link.expiresAt")
    LinkInfoResponse toInfoResponse(Link link, long clicks);
}