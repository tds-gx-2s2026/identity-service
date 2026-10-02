package com.udesax.identity_service.service;

import java.io.IOException;
import java.io.InputStream;
import org.springframework.core.io.Resource;

public interface ImageStorage {
    String store(InputStream stream, long contentLength, long maxBytes, String extension) throws IOException;

    Resource load(String key);

    void delete(String key);
}
