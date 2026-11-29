package com.atg.api.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VpsFileStorageTest {

    @TempDir
    Path uploadRoot;

    @Test
    void storesSupportAttachmentsOnDiskAndReturnsTheirPublicUrl() throws Exception {
        VpsFileStorage storage = new VpsFileStorage(uploadRoot.toString(), "https://api.example.test/");
        MockMultipartFile file = new MockMultipartFile(
                "file", "proof.pdf", "application/pdf", new byte[]{1, 2, 3});

        String url = storage.storeSupportAttachment(file, ".pdf", "application/pdf");

        assertThat(url).startsWith("https://api.example.test/uploads/support-attachments/");
        Matcher filename = Pattern.compile("/uploads/support-attachments/([0-9a-f-]{36}\\.pdf)$")
                .matcher(url);
        assertThat(filename.matches()).isTrue();
        assertThat(Files.readAllBytes(uploadRoot.resolve("support-attachments")
                .resolve(filename.group(1)))).containsExactly(1, 2, 3);
    }

    @Test
    void rejectsEmptyFilesAndUnsafeExtensions() {
        VpsFileStorage storage = new VpsFileStorage(uploadRoot.toString(), "https://api.example.test");
        MockMultipartFile empty = new MockMultipartFile("file", "empty.pdf", "application/pdf", new byte[0]);
        MockMultipartFile file = new MockMultipartFile("file", "proof.pdf", "application/pdf", new byte[]{1});

        assertThatThrownBy(() -> storage.storeUpload(empty, ".pdf"))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(error -> ((ResponseStatusException) error).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThatThrownBy(() -> storage.storeUpload(file, "../pdf"))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(error -> ((ResponseStatusException) error).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
