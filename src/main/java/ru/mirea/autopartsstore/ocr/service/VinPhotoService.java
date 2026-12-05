package ru.mirea.autopartsstore.ocr.service;

import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** PaddleOCR-based VIN extraction used by the website and Telegram bot.
 * A persistent Python process loads the OCR models once and serves images in turn.
 * Uploaded images are deleted immediately after processing.
 */
@Service
public class VinPhotoService {
    public static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final Pattern VIN_PATTERN = Pattern.compile("(?<![A-Z0-9])[A-HJ-NPR-Z0-9]{17}(?![A-Z0-9])");
    private static final int INITIALIZATION_TIMEOUT_SECONDS = 180;
    private static final int RECOGNITION_TIMEOUT_SECONDS = 90;

    private final String python;
    private final Path script;
    private final String modelRoot;
    private Process worker;
    private BufferedWriter workerInput;
    private BlockingQueue<String> messages;

    public VinPhotoService(
            @Value("${ocr.python:python3}") String python,
            @Value("${ocr.script:ocr/paddle_vin_worker.py}") String script,
            @Value("${ocr.model-root:}") String modelRoot) {
        this.python = python;
        this.script = Path.of(script).toAbsolutePath().normalize();
        this.modelRoot = modelRoot;
    }

    /** Serialized because a single model instance reads one image at a time. */
    public synchronized String recognizeVin(byte[] image, String mimeType) {
        validate(image, mimeType);
        String mime = mimeType.toLowerCase(Locale.ROOT);
        Path temporaryImage = null;
        try {
            temporaryImage = Files.createTempFile("autoparts-vin-", mime.equals("image/png") ? ".png" : ".jpg");
            Files.write(temporaryImage, image);
            ensureWorker();
            workerInput.write(temporaryImage.toString());
            workerInput.newLine();
            workerInput.flush();

            String response = messages.poll(RECOGNITION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (response == null) {
                stopWorker();
                throw new OcrException("PaddleOCR не ответил за 90 секунд. Повторите попытку");
            }
            if (response.startsWith("VIN\t")) {
                String vin = response.substring(4);
                if (extractVin(vin) != null && vin.equals(extractVin(vin))) {
                    return vin;
                }
                throw new OcrException("OCR вернул некорректный VIN. Введите номер вручную");
            }
            if (response.startsWith("ERR\t")) {
                throw new OcrException(response.substring(4));
            }
            stopWorker();
            throw new OcrException("Неожиданный ответ OCR. Повторите попытку");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            stopWorker();
            throw new OcrException("Распознавание прервано", ex);
        } catch (IOException ex) {
            stopWorker();
            throw new OcrException("Не удалось запустить PaddleOCR. Проверьте OCR_PYTHON и окружение ocr-env", ex);
        } finally {
            if (temporaryImage != null) {
                try { Files.deleteIfExists(temporaryImage); } catch (IOException ignored) { }
            }
        }
    }

    private void ensureWorker() throws IOException, InterruptedException {
        if (worker != null && worker.isAlive()) return;
        stopWorker();
        if (!Files.isRegularFile(script)) {
            throw new OcrException("Не найден Python-скрипт OCR: " + script);
        }
        ProcessBuilder builder = new ProcessBuilder(python, "-u", script.toString(), "--serve");
        builder.redirectError(ProcessBuilder.Redirect.INHERIT);
        builder.environment().put("PYTHONUNBUFFERED", "1");
        builder.environment().put("PADDLE_PDX_DISABLE_MODEL_SOURCE_CHECK", "1");
        if (modelRoot != null && !modelRoot.isBlank()) {
            builder.environment().put("OCR_MODEL_ROOT", modelRoot);
        }
        worker = builder.start();
        workerInput = new BufferedWriter(new OutputStreamWriter(worker.getOutputStream(), StandardCharsets.UTF_8));
        BlockingQueue<String> queue = new LinkedBlockingQueue<>();
        messages = queue;
        Process running = worker;
        Thread reader = new Thread(() -> readResponses(running, queue), "paddleocr-stdout-reader");
        reader.setDaemon(true);
        reader.start();
        String ready = queue.poll(INITIALIZATION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        if (!"READY".equals(ready)) {
            stopWorker();
            if (ready != null && ready.startsWith("INIT_ERROR\t")) {
                throw new OcrException("PaddleOCR не запустился: " + ready.substring(11));
            }
            throw new OcrException("PaddleOCR не запустился. Проверьте OCR_PYTHON, модели и stderr сервера");
        }
    }

    private static void readResponses(Process process, BlockingQueue<String> queue) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.equals("READY") || line.startsWith("VIN\t")
                        || line.startsWith("ERR\t") || line.startsWith("INIT_ERROR\t")) {
                    queue.offer(line);
                }
            }
        } catch (IOException ignored) {
            // Parent request will report the failure and start a fresh worker on the next call.
        } finally {
            queue.offer("WORKER_EXIT");
        }
    }

    private static void validate(byte[] data, String mimeType) {
        if (data == null || data.length == 0 || data.length > MAX_BYTES) {
            throw new IllegalArgumentException("Фото должно быть размером до 5 МБ");
        }
        String mime = mimeType == null ? "" : mimeType.toLowerCase(Locale.ROOT);
        if (!mime.equals("image/jpeg") && !mime.equals("image/png")) {
            throw new IllegalArgumentException("Принимаются только фотографии JPG или PNG");
        }
        if (!validImageSignature(data, mime)) {
            throw new IllegalArgumentException("Файл не похож на изображение указанного типа");
        }
    }

    private static boolean validImageSignature(byte[] data, String mime) {
        if (mime.equals("image/png")) return data.length > 8 && (data[0] & 255) == 0x89
                && data[1] == 'P' && data[2] == 'N' && data[3] == 'G';
        return data.length > 3 && (data[0] & 255) == 0xFF && (data[1] & 255) == 0xD8;
    }

    /** Strict VIN format, excluding the easily confused letters I, O and Q. */
    public static String extractVin(String ocrText) {
        if (ocrText == null) return null;
        String normalized = ocrText.toUpperCase(Locale.ROOT).replaceAll("[\\s\\-]+", " ");
        Matcher matcher = VIN_PATTERN.matcher(normalized);
        return matcher.find() ? matcher.group() : null;
    }

    @PreDestroy
    public synchronized void shutdown() {
        stopWorker();
    }

    private void stopWorker() {
        if (worker != null) {
            worker.destroyForcibly();
            worker = null;
        }
        workerInput = null;
        messages = null;
    }

    public static class OcrException extends RuntimeException {
        public OcrException(String message) { super(message); }
        public OcrException(String message, Throwable cause) { super(message, cause); }
    }
}
