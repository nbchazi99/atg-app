package com.atg.api.service;

import java.nio.file.StandardCopyOption;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;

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
        this.baseUrl = baseUrl == null ? "" : baseUrl.replaceAll("/+$", "");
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
                // The temporary file is in the destination directory, so the fallback stays on one filesystem.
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
        return baseUrl + "/uploads/" + relative;
    }
}
