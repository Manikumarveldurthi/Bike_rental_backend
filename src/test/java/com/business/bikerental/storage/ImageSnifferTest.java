package com.business.bikerental.storage;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class ImageSnifferTest {
    private static byte[] pad(int... head) {
        byte[] b = new byte[32];
        for (int i = 0; i < head.length; i++) b[i] = (byte) head[i];
        return b;
    }

    @Test void recognisesJpeg() { assertEquals("jpg", ImageSniffer.detectExtension(pad(0xFF, 0xD8, 0xFF, 0xE0)).orElseThrow()); }

    @Test void recognisesPng() {
        assertEquals("png", ImageSniffer.detectExtension(pad(0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)).orElseThrow());
    }

    @Test void recognisesWebp() {
        byte[] b = pad('R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P');
        assertEquals("webp", ImageSniffer.detectExtension(b).orElseThrow());
    }

    @Test void rejectsSvgHtmlScriptAndPdfEvenIfNamedLikeImages() {
        for (String s : new String[]{"<svg xmlns='http://www.w3.org/2000/svg' onload='alert(1)'/>", "<html><script>alert(1)</script>", "%PDF-1.7 fake pdf bytes", "GIF89a......................"}) {
            assertTrue(ImageSniffer.detectExtension(s.getBytes(StandardCharsets.UTF_8)).isEmpty(), s);
        }
    }

    @Test void rejectsEmptyTinyAndNull() {
        assertTrue(ImageSniffer.detectExtension(null).isEmpty());
        assertTrue(ImageSniffer.detectExtension(new byte[0]).isEmpty());
        assertTrue(ImageSniffer.detectExtension(Arrays.copyOf(pad(0xFF, 0xD8, 0xFF), 5)).isEmpty());
    }

    @Test void rejectsRiffThatIsNotWebp() {
        assertTrue(ImageSniffer.detectExtension(pad('R', 'I', 'F', 'F', 0, 0, 0, 0, 'A', 'V', 'I', ' ')).isEmpty());
    }
}
