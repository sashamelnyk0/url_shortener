package com.sasha.urlshortener.link;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LinkClickRepository extends JpaRepository<LinkClick, String> {
    @Modifying
    @Query(value = """
            INSERT INTO link_clicks (short_code, clicks)
            VALUES (:code, :delta)
            ON CONFLICT (short_code)
            DO UPDATE SET clicks = link_clicks.clicks + EXCLUDED.clicks
            """, nativeQuery = true)
    void addClicks(@Param("code") String code, @Param("delta") long delta);
}