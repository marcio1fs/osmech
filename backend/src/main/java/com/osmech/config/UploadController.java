package com.osmech.config;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/uploads/logos")
@RequiredArgsConstructor
public class UploadController {

    @Value("${app.upload.logo-dir:/app/uploads/logos}")
    private String logoDir;

    private static final Map<String, MediaType> ALLOWED_TYPES = Map.of(
            ".jpg", MediaType.IMAGE_JPEG,
            ".jpeg", MediaType.IMAGE_JPEG,
            ".png", MediaType.IMAGE_PNG
    );
    private static final Set<String> ALLOWED_EXTENSIONS = ALLOWED_TYPES.keySet();

    @GetMapping("/{filename:.+}")
    public ResponseEntity<Resource> getLogo(@PathVariable String filename) throws Exception {
        // Bloqueia path traversal e caracteres perigosos
        if (filename.contains("..") || filename.contains("/") || filename.contains("\\")) {
            return ResponseEntity.notFound().build();
        }
        String lower = filename.toLowerCase(Locale.ROOT);
        String ext = lower.contains(".") ? lower.substring(lower.lastIndexOf('.')) : "";
        // Whitelist estrita: apenas imagens permitidas são servidas
        if (!ALLOWED_EXTENSIONS.contains(ext)) {
            return ResponseEntity.notFound().build();
        }

        Path dir = Path.of(logoDir).toAbsolutePath().normalize();
        Path file = dir.resolve(filename).normalize();
        if (!file.startsWith(dir) || !Files.exists(file) || !Files.isRegularFile(file)) {
            return ResponseEntity.notFound().build();
        }

        MediaType mediaType = ALLOWED_TYPES.get(ext);
        Resource resource = new UrlResource(file.toUri());
        return ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'; sandbox")
                .cacheControl(CacheControl.maxAge(Duration.ofDays(30)).cachePublic())
                .body(resource);
    }
}
