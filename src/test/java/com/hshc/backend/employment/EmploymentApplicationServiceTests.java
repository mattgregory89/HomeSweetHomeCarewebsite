package com.hshc.backend.employment;

import com.hshc.backend.collecteddata.EmailValidationService;
import com.hshc.backend.collecteddata.RecaptchaService;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionJavaScript;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.nio.file.attribute.PosixFilePermission;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Set;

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

    @Test
    void rejectsExternalRelationshipsAnywhereInDocxPackage() throws Exception {
        String relationships = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"https://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink\" "
                + "Target=\"https://example.test\" TargetMode=\"External\"/>"
                + "</Relationships>";

        assertThrows(ResponseStatusException.class, () -> storage().validate(
                new MockMultipartFile("resume", "resume.docx", "application/octet-stream",
                        validDocx(Map.of("custom/_rels/metadata.xml.rels", relationships)))));
    }

    @Test
    void rejectsMacroFilesMalformedArchivesAndXmlEntities() throws Exception {
        assertThrows(ResponseStatusException.class, () -> storage().validate(
                new MockMultipartFile("resume", "resume.docx", "application/octet-stream",
                        validDocx(Map.of("word/vbaProject.bin", "macro")))));
        assertThrows(ResponseStatusException.class, () -> storage().validate(
                new MockMultipartFile("resume", "resume.docx", "application/octet-stream", new byte[]{1, 2, 3})));

        String hostileXml = "<!DOCTYPE document [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>"
                + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
                + "<w:body>&x;</w:body></w:document>";
        assertThrows(ResponseStatusException.class, () -> storage().validate(
                new MockMultipartFile("resume", "resume.docx", "application/octet-stream",
                        validDocx(Map.of("word/document.xml", hostileXml)))));
    }

    @Test
    void rejectsZipBombsAndActivePdfContent() throws Exception {
        ByteArrayOutputStream archive = new ByteArrayOutputStream();
        try (var zip = new java.util.zip.ZipOutputStream(archive)) {
            addZipEntry(zip, "[Content_Types].xml", "<?xml version=\"1.0\"?>"
                    + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                    + "<Override PartName=\"/word/document.xml\" "
                    + "ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
                    + "</Types>");
            addZipEntry(zip, "word/document.xml", "<document/>");
            zip.putNextEntry(new java.util.zip.ZipEntry("word/media/image.png"));
            zip.write(new byte[21 * 1024 * 1024]);
            zip.closeEntry();
        }
        assertThrows(ResponseStatusException.class, () -> storage().validate(
                new MockMultipartFile("resume", "resume.docx", "application/octet-stream", archive.toByteArray())));

        ByteArrayOutputStream pdfBytes = new ByteArrayOutputStream();
        try (PDDocument document = new PDDocument()) {
            document.addPage(new PDPage());
            document.getDocumentCatalog().setOpenAction(new PDActionJavaScript("app.alert('not run');"));
            document.save(pdfBytes);
        }
        assertThrows(ResponseStatusException.class, () -> storage().validate(
                new MockMultipartFile("resume", "resume.pdf", "application/pdf", pdfBytes.toByteArray())));
    }

    @Test
    void rejectsUnsafeResumeFilenamesAndSetsPrivateStoragePermissions() throws Exception {
        ResumeStorageService storage = storage();
        byte[] pdf = validPdf();
        assertThrows(ResponseStatusException.class, () -> storage.validate(
                new MockMultipartFile("resume", "unsafe\nname.pdf", "application/pdf", pdf)));
        assertThrows(ResponseStatusException.class, () -> storage.validate(
                new MockMultipartFile("resume", "a".repeat(252) + ".pdf", "application/pdf", pdf)));

        var stored = storage.store(new ResumeStorageService.ValidatedResume(
                "safe.pdf", "application/pdf", pdf, "pdf"));
        Path file = tempDirectory.resolve(stored.identifier() + ".pdf");
        assertEquals(Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                Files.getPosixFilePermissions(file));
        assertEquals(Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE,
                        PosixFilePermission.OWNER_EXECUTE),
                Files.getPosixFilePermissions(tempDirectory));
    }

    @Test
    void refusesSymlinkedResumeFilesAndStorageDirectories() throws Exception {
        ResumeStorageService storage = storage();
        byte[] pdf = validPdf();
        var stored = storage.store(new ResumeStorageService.ValidatedResume(
                "safe.pdf", "application/pdf", pdf, "pdf"));
        Path outside = tempDirectory.resolve("outside.pdf");
        Files.write(outside, pdf);
        Path storedPath = tempDirectory.resolve(stored.identifier() + ".pdf");
        Files.delete(storedPath);
        Files.createSymbolicLink(storedPath, outside);
        assertThrows(ResponseStatusException.class,
                () -> storage.getStoredPath(stored.identifier(), "application/pdf"));

        Path realDirectory = tempDirectory.resolve("real-resumes");
        Files.createDirectory(realDirectory);
        Path linkedDirectory = tempDirectory.resolve("linked-resumes");
        Files.createSymbolicLink(linkedDirectory, realDirectory);
        ResumeStorageService linkedStorage = new ResumeStorageService(linkedDirectory.toString());
        assertThrows(ResponseStatusException.class, () -> linkedStorage.store(
                new ResumeStorageService.ValidatedResume("safe.pdf", "application/pdf", pdf, "pdf")));
    }

    private EmploymentApplicationRequest request() {
        return new EmploymentApplicationRequest(
                "Taylor", "Example", "taylor@example.test", "3ea28f75-210d-4cce-bb6b-b36c9a7c7d11",
                "302-555-0188", "Dover", "Delaware", "19901",
                "Caregiver", "Part-time", "No experience", List.of("Weekdays"), "",
                "Yes", "Yes", "No", "No", "No", "No", "Yes",
                "", "", "I enjoy helping people.", "", true, "token");
    }

    private ResumeStorageService storage() {
        return new ResumeStorageService(tempDirectory.toString());
    }

    private byte[] validDocx() throws Exception {
        return validDocx(Map.of());
    }

    private byte[] validDocx(Map<String, String> additionalEntries) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("[Content_Types].xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Override PartName=\"/word/document.xml\" "
                + "ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
                + "</Types>");
        entries.put("word/document.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
                + "<w:body/></w:document>");
        entries.putAll(additionalEntries);
        try (var zip = new java.util.zip.ZipOutputStream(output)) {
            for (var entry : entries.entrySet()) {
                addZipEntry(zip, entry.getKey(), entry.getValue());
            }
        }
        return output.toByteArray();
    }

    private void addZipEntry(java.util.zip.ZipOutputStream zip, String name, String content) throws Exception {
        zip.putNextEntry(new java.util.zip.ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private byte[] validPdf() throws Exception {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            document.addPage(new PDPage());
            document.save(output);
            return output.toByteArray();
        }
    }
}
