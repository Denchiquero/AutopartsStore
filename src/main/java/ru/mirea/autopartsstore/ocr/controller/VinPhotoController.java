package ru.mirea.autopartsstore.ocr.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import ru.mirea.autopartsstore.ocr.service.VinPhotoService;

import java.io.IOException;

@RestController
@RequestMapping("/api/part-finder")
public class VinPhotoController {
    private final VinPhotoService photoService;

    public VinPhotoController(VinPhotoService photoService) {
        this.photoService = photoService;
    }

    public record OcrResponse(String vin, String message) { }

    @PostMapping("/ocr")
    public OcrResponse ocr(@RequestParam("file") MultipartFile file) throws IOException {
        String vin = photoService.recognizeVin(file.getBytes(), file.getContentType());
        return new OcrResponse(vin, "Проверьте VIN по оригиналу документа перед поиском");
    }

    @ExceptionHandler(VinPhotoService.OcrException.class)
    public ResponseEntity<OcrResponse> handleOcrError(VinPhotoService.OcrException ex) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(new OcrResponse(null, ex.getMessage()));
    }
}
