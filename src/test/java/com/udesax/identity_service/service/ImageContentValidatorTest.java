package com.udesax.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import org.junit.jupiter.api.Test;

class ImageContentValidatorTest {

    @Test
    void aceptaJpegConMultiplesScansConsecutivos() throws Exception {
        byte[] jpeg = {
            (byte) 0xff,
            (byte) 0xd8,
            (byte) 0xff,
            (byte) 0xc0,
            0x00,
            0x02,
            (byte) 0xff,
            (byte) 0xda,
            0x00,
            0x02,
            0x01,
            (byte) 0xff,
            0x00,
            0x02,
            (byte) 0xff,
            (byte) 0xda,
            0x00,
            0x02,
            0x03,
            (byte) 0xff,
            0x00,
            0x04,
            (byte) 0xff,
            (byte) 0xd9
        };

        assertThat(ImageContentValidator.validate(new ByteArrayInputStream(jpeg), jpeg.length))
                .isEqualTo("jpg");
    }
}
