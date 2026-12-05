package ru.mirea.autopartsstore.ocr.service;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VinPhotoServiceTest {
    @Test
    void extractsVinWithoutOcrSpecificLetters() {
        assertEquals("YV1CM713691510241", VinPhotoService.extractVin("VIN: YV1CM713691510241\nДвигатель"));
        assertNull(VinPhotoService.extractVin("VIN: YV1CM71369I510241"));
    }

    @Test
    void rejectsUnsupportedFileWithoutStartingPython() {
        VinPhotoService service = new VinPhotoService("missing-python", "missing-script.py", "");
        assertThrows(IllegalArgumentException.class,
                () -> service.recognizeVin(new byte[]{1, 2, 3, 4}, "image/gif"));
        service.shutdown();
    }
}
