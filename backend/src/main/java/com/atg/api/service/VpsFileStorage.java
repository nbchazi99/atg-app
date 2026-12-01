package com.atg.api.service;

import java.io.IOException;
import java.net.URI;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/** Stores uploads on the API server's persistent VPS filesystem. */
@Service
public class VpsFileStorage {

    private static final Logger log = LoggerFactory.getLogger(VpsFileStorage.class);
    private static final Set<String> FOLDERS = Set.of(
            "", "course-assets", "chat-attachments", "support-attachments");

    private final Path root;
    private final String baseUrl;

    public VpsFileStorage(
            @Value("${app.upload.dir:./uploads}") String uploadDir,
            @Value("${app.base-url:http://localhost:8080}") String baseUrl) {
        this.root = Path.of(uploadDir).toAbsolutePath().normalize();
        this.baseUrl = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+", "");
    }

    public String store(MultipartFile file, String extension, String contentType) {
        return storeInFolder(file, "course-assets", extension);
    }

    public String storeChatAttachment(MultipartFile file, String extension, String contentType) {
        return storeInFolder(file, "chat-attachments", extension);
    }

    public String storeSupportAttachment(MultipartFile file, String extension, String contentType) {
        return storeInFolder(file, "support-attachments", extension);
    }

    public String storeUpload(MultipartFile file, String extension) {
        return storeInFolder(file, "", extension);
    }

    public boolean isValidSupportAttachmentUrl(String value) {
        if (value == null || value.isBlank() || value.length() > 2048) return false;
        try {
            URI uri = URI.create(value);
            URI base = URI.create(baseUrl);
            String scheme = uri.getScheme();
            if (scheme == null
                    || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))
                    || uri.getRawQuery() != null
                    || uri.getRawFragment() != null
                    || uri.getHost() == null
                    || base.getScheme() == null
                    || !scheme.equalsIgnoreCase(base.getScheme())
                    || !uri.getHost().equalsIgnoreCase(base.getHost())
                    || uri.getPort() != base.getPort()) {
                return false;
            }

            String basePath = base.getRawPath() == null
                    ? ""
                    : base.getRawPath().replaceAll("/+$", "");
            String prefix = (basePath.isEmpty() ? "" : basePath)
                    + "/uploads/support-attachments/";
            if (!prefix.startsWith("/")) prefix = "/" + prefix;
            return uri.getRawPath() != null
                    && uri.getRawPath().startsWith(prefix)
                    && uri.getRawPath().length() > prefix.length();
        } catch (IllegalArgumentException | NullPointerException error) {
            return false;
        }
    }

    private String storeInFolder(MultipartFile file, String folder, String extension) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No file received");
        }
        if (!FOLDERS.contains(folder) || extension == null || !extension.matches("\\.[a-z0-9]{1,10}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid upload destination");
        }

        String filename = UUID.randomUUID() + extension;
        Path directory = folder.isEmpty() ? root : root.resolve(folder).normalize();
        Path destination = directory.resolve(filename).normalize();
        if (!destination.startsWith(root)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid upload destination");
        }

        Path temporaryFile = null;
        try {
            Files.createDirectories(directory);
            temporaryFile = Files.createTempFile(directory, ".upload-", ".tmp");
            try (var input = file.getInputStream()) {
                Files.copy(input, temporaryFile, StandardCopyOption.REPLACE_EXISTING);
            }
            try {
                Files.move(temporaryFile, destination, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporaryFile, destination);
            }
        } catch (IOException error) {
            log.error("Could not save uploaded file to VPS storage", error);
            throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR, "Could not save the file", error);
        } finally {
            if (temporaryFile != null) {
                try {
                    Files.deleteIfExists(temporaryFile);
                } catch (IOException cleanupError) {
                    log.warn("Could not remove temporary upload file", cleanupError);
                }
            }
        }

        String relative = folder.isEmpty() ? filename : folder + "/" + filename;
        String generatedUrl = baseUrl + "/uploads/" + relative;
        if ("support-attachments".equals(folder) && !isValidSupportAttachmentUrl(generatedUrl)) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Generated support attachment URL is invalid");
        }
        return generatedUrl;
    }
}
