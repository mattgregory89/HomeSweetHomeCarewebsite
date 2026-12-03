package com.hshc.backend.employment;

import com.hshc.backend.collecteddata.EmailValidationService;
import com.hshc.backend.collecteddata.RecaptchaService;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EmploymentApplicationServiceTests {

    @TempDir Path tempDirectory;

    @Test
    void removesStoredResumeWhenDatabasePersistenceFails() throws Exception {
        EmploymentApplicationRepository repository = mock(EmploymentApplicationRepository.class);
        RecaptchaService recaptcha = mock(RecaptchaService.class);
        EmploymentEmailService emailService = mock(EmploymentEmailService.class);
        when(recaptcha.isValid("token")).thenReturn(true);
        when(repository.saveAndFlush(any(EmploymentApplication.class)))
                .thenThrow(new DataIntegrityViolationException("fictional database error"));
        ResumeStorageService storage = new ResumeStorageService(tempDirectory.toString());
        EmploymentApplicationService service = new EmploymentApplicationService(repository, recaptcha,
                new EmailValidationService(), storage, emailService);

        assertThrows(ResponseStatusException.class, () -> service.submit(request(),
                new MockMultipartFile("resume", "resume.pdf", "application/pdf", validPdf())));

        try (var files = Files.list(tempDirectory)) {
            assertEquals(0, files.count());
        }
    }

    @Test
    void reportsResumeStorageFailureWithoutCreatingFiles() throws Exception {
        Path occupiedPath = tempDirectory.resolve("not-a-directory");
        Files.writeString(occupiedPath, "not a directory");
        ResumeStorageService storage = new ResumeStorageService(occupiedPath.toString());
        var resume = new ResumeStorageService.ValidatedResume("resume.pdf", "application/pdf",
                new byte[]{1, 2, 3}, "pdf");

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> storage.store(resume));

        assertEquals(500, exception.getStatusCode().value());
        assertTrue(Files.isRegularFile(occupiedPath));
    }

    private EmploymentApplicationRequest request() {
        return new EmploymentApplicationRequest(
                "Taylor", "Example", "taylor@example.test", "302-555-0188", "Dover", "Delaware", "19901",
                "Caregiver", "Part-time", "No experience", List.of("Weekdays"), "",
                "Yes", "Yes", "No", "No", "No", "No", "Yes",
                "", "", "I enjoy helping people.", "", true, "token");
    }

    private byte[] validPdf() throws Exception {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            document.addPage(new PDPage());
            document.save(output);
            return output.toByteArray();
        }
    }
}
