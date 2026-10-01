package com.udesax.identity_service.service;

import org.springframework.core.io.Resource;
import java.io.IOException;
import java.io.InputStream;

public interface ImageStorage {
    String store(InputStream stream, long contentLength, long maxBytes, String extension) throws IOException;
    Resource load(String key);
    void delete(String key);
}
