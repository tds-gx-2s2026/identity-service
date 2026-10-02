package com.udesax.identity_service.service;

import com.udesax.identity_service.exception.InvalidImageException;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.zip.CRC32;

final class ImageContentValidator {
    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a};
    private static final int BUFFER_SIZE = 8192;

    private ImageContentValidator() {}

    static String validate(InputStream source, long maxBytes) throws IOException {
        try (BufferedInputStream input = new BufferedInputStream(source)) {
            input.mark(PNG_SIGNATURE.length);
            byte[] signature = input.readNBytes(PNG_SIGNATURE.length);
            input.reset();
            if (Arrays.equals(signature, PNG_SIGNATURE)) {
                validatePng(input, maxBytes);
                return "png";
            }
            if (signature.length >= 3
                    && (signature[0] & 0xff) == 0xff
                    && (signature[1] & 0xff) == 0xd8
                    && (signature[2] & 0xff) == 0xff) {
                validateJpeg(input, maxBytes);
                return "jpg";
            }
            throw invalid();
        }
    }

    private static void validatePng(InputStream source, long maxBytes) throws IOException {
        CountingInputStream counting = new CountingInputStream(source, maxBytes);
        DataInputStream input = new DataInputStream(counting);
        if (!Arrays.equals(input.readNBytes(PNG_SIGNATURE.length), PNG_SIGNATURE)) {
            throw invalid();
        }

        boolean first = true;
        boolean sawIdat = false;
        byte[] buffer = new byte[BUFFER_SIZE];
        while (true) {
            long length;
            try {
                length = Integer.toUnsignedLong(input.readInt());
            } catch (EOFException exception) {
                throw invalid();
            }
            if (length > maxBytes) {
                throw invalid();
            }
            byte[] type = input.readNBytes(4);
            if (type.length != 4) {
                throw invalid();
            }
            String chunkType = new String(type, java.nio.charset.StandardCharsets.US_ASCII);
            if (first && (!"IHDR".equals(chunkType) || length != 13)) {
                throw invalid();
            }
            if (!first && "IHDR".equals(chunkType)) {
                throw invalid();
            }

            CRC32 crc = new CRC32();
            crc.update(type);
            long remaining = length;
            while (remaining > 0) {
                int read = input.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                if (read < 0) {
                    throw invalid();
                }
                crc.update(buffer, 0, read);
                remaining -= read;
            }
            long expected = Integer.toUnsignedLong(input.readInt());
            if (crc.getValue() != expected) {
                throw invalid();
            }

            if ("IDAT".equals(chunkType)) {
                sawIdat = true;
            }
            if ("IEND".equals(chunkType)) {
                if (length != 0 || !sawIdat || input.read() != -1) {
                    throw invalid();
                }
                return;
            }
            first = false;
        }
    }

    private static void validateJpeg(InputStream source, long maxBytes) throws IOException {
        CountingInputStream input = new CountingInputStream(source, maxBytes);
        if (input.read() != 0xff || input.read() != 0xd8) {
            throw invalid();
        }
        boolean sawFrame = false;
        boolean sawScan = false;

        int marker = nextMarker(input);
        while (true) {
            if (marker == 0xd9) {
                if (!sawFrame || !sawScan || input.read() != -1) {
                    throw invalid();
                }
                return;
            }
            if (marker == 0xda) {
                sawScan = true;
                skipSegment(input);
                marker = scanUntilMarker(input);
                continue;
            }
            if (isStartOfFrame(marker)) {
                sawFrame = true;
            }
            if (marker != 0x01 && (marker < 0xd0 || marker > 0xd7)) {
                skipSegment(input);
            }
            marker = nextMarker(input);
        }
    }

    private static int nextMarker(InputStream input) throws IOException {
        int value;
        do {
            value = input.read();
            if (value < 0) {
                throw invalid();
            }
        } while (value != 0xff);
        do {
            value = input.read();
            if (value < 0) {
                throw invalid();
            }
        } while (value == 0xff);
        if (value == 0x00 || value == 0xd8) {
            throw invalid();
        }
        return value;
    }

    private static int scanUntilMarker(InputStream input) throws IOException {
        while (true) {
            int value = input.read();
            if (value < 0) {
                throw invalid();
            }
            if (value != 0xff) {
                continue;
            }
            do {
                value = input.read();
                if (value < 0) {
                    throw invalid();
                }
            } while (value == 0xff);
            if (value == 0x00) {
                continue;
            }
            if (value >= 0xd0 && value <= 0xd7) {
                continue;
            }
            return value;
        }
    }

    private static void skipSegment(InputStream input) throws IOException {
        int high = input.read();
        int low = input.read();
        if (high < 0 || low < 0) {
            throw invalid();
        }
        int length = (high << 8) | low;
        if (length < 2) {
            throw invalid();
        }
        long remaining = length - 2L;
        while (remaining > 0) {
            long skipped = input.skip(remaining);
            if (skipped == 0) {
                if (input.read() < 0) {
                    throw invalid();
                }
                skipped = 1;
            }
            remaining -= skipped;
        }
    }

    private static boolean isStartOfFrame(int marker) {
        return marker >= 0xc0 && marker <= 0xcf && marker != 0xc4 && marker != 0xc8 && marker != 0xcc;
    }

    private static InvalidImageException invalid() {
        return new InvalidImageException("Solo se aceptan imágenes JPG o PNG válidas");
    }

    private static final class CountingInputStream extends java.io.FilterInputStream {
        private final long maxBytes;
        private long count;

        private CountingInputStream(InputStream input, long maxBytes) {
            super(input);
            this.maxBytes = maxBytes;
        }

        @Override
        public int read() throws IOException {
            int value = super.read();
            if (value >= 0) {
                add(1);
            }
            return value;
        }

        @Override
        public int read(byte[] bytes, int offset, int length) throws IOException {
            int read = super.read(bytes, offset, length);
            if (read > 0) {
                add(read);
            }
            return read;
        }

        private void add(long amount) {
            count += amount;
            if (count > maxBytes) {
                throw new InvalidImageException("La imagen supera el tamaño permitido");
            }
        }
    }
}
