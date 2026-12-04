package com.kinetic.media.api;

import com.kinetic.media.domain.MediaAsset;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.time.Duration;

public final class MediaResponseHelper {

    private MediaResponseHelper() {
    }

    public static ResponseEntity<byte[]> binaryImage(MediaAsset asset) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(asset.contentType()));
        headers.setContentLength(asset.content().length);
        headers.setCacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePrivate().mustRevalidate());
        headers.setContentDisposition(ContentDisposition.inline().build());
        headers.set("X-Content-Type-Options", "nosniff");
        return ResponseEntity.ok().headers(headers).body(asset.content());
    }
}
