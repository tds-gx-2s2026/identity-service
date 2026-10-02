package com.udesax.identity_service.controller;

import com.udesax.identity_service.exception.ImageKeyCollisionException;
import com.udesax.identity_service.exception.ImageNotFoundException;
import com.udesax.identity_service.exception.ImageStorageUnavailableException;
import com.udesax.identity_service.service.ImageStorage;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/media")
@RequiredArgsConstructor
public class MediaController {
    private final ImageStorage storage;

    @GetMapping(value = "/default-avatar.svg", produces = "image/svg+xml")
    public String defaultAvatar() {
        return "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"128\" height=\"128\" viewBox=\"0 0 128 128\">"
                + "<rect width=\"128\" height=\"128\" rx=\"64\" fill=\"#d8dee9\"/>"
                + "<circle cx=\"64\" cy=\"48\" r=\"24\" fill=\"#6b7280\"/>"
                + "<path d=\"M22 118c4-28 20-42 42-42s38 14 42 42\" fill=\"#6b7280\"/></svg>";
    }

    @GetMapping("/{key:.+}")
    public ResponseEntity<Resource> image(@PathVariable String key) {
        String contentType = key.endsWith(".png") ? "image/png" : "image/jpeg";
        return ResponseEntity.ok().header("Content-Type", contentType).body(storage.load(key));
    }

    @ExceptionHandler(ImageNotFoundException.class)
    ResponseEntity<Void> imagenNoEncontrada() {
        return ResponseEntity.notFound().build();
    }

    @ExceptionHandler({ImageStorageUnavailableException.class, ImageKeyCollisionException.class})
    ResponseEntity<Void> storageNoDisponible() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
    }
}
