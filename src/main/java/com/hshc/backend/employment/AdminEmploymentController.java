package com.hshc.backend.employment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/employment")
public class AdminEmploymentController {

    private final EmploymentApplicationService service;
    private final ResumeStorageService resumeStorageService;
    private final String adminApiKey;

    public AdminEmploymentController(
            EmploymentApplicationService service,
            ResumeStorageService resumeStorageService,
            @Value("${app.admin.api-key:}") String adminApiKey) {
        this.service = service;
        this.resumeStorageService = resumeStorageService;
        this.adminApiKey = adminApiKey;
    }

    @GetMapping
    public ResponseEntity<List<EmploymentApplicationSummary>> list(
            @RequestHeader(name = "X-Admin-Key", required = false) String providedApiKey,
            @RequestParam(required = false) EmploymentApplicationStatus status,
            @RequestParam(required = false) String q) {
        authorize(providedApiKey);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.list(status, q));
    }

    @GetMapping("/{id}")
    public ResponseEntity<EmploymentApplicationResponse> details(
            @RequestHeader(name = "X-Admin-Key", required = false) String providedApiKey,
            @PathVariable long id) {
        authorize(providedApiKey);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.get(id));
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<EmploymentApplicationResponse> updateStatus(
            @RequestHeader(name = "X-Admin-Key", required = false) String providedApiKey,
            @PathVariable long id,
            @RequestBody StatusUpdateRequest request) {
        authorize(providedApiKey);
        EmploymentApplicationStatus status;
        try {
            status = EmploymentApplicationStatus.valueOf(request.status());
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select a valid application status.");
        }
        service.updateStatus(id, status);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.get(id));
    }

    @GetMapping("/{id}/resume")
    public ResponseEntity<Resource> downloadResume(
            @RequestHeader(name = "X-Admin-Key", required = false) String providedApiKey,
            @PathVariable long id) throws IOException {
        authorize(providedApiKey);
        EmploymentApplication application = service.findApplication(id);
        if (application.getResumeStorageIdentifier() == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resume not found.");
        }
        var path = resumeStorageService.getStoredPath(application.getResumeStorageIdentifier(),
                application.getResumeContentType());
        String filename = safeDownloadFilename(application.getResumeOriginalFilename());
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(application.getResumeContentType()));
        headers.setContentDisposition(ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build());
        headers.set("X-Content-Type-Options", "nosniff");
        headers.setCacheControl(CacheControl.noStore());
        try {
            return ResponseEntity.ok().headers(headers).body(new ByteArrayResource(Files.readAllBytes(path)));
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "The resume could not be downloaded.");
        }
    }

    private void authorize(String providedApiKey) {
        if (!StringUtils.hasText(adminApiKey) || !StringUtils.hasText(providedApiKey)
                || !constantTimeEquals(adminApiKey, providedApiKey)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid admin key.");
        }
    }

    private boolean constantTimeEquals(String expected, String provided) {
        try {
            return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                    provided.getBytes(StandardCharsets.UTF_8));
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private String safeDownloadFilename(String originalFilename) {
        if (originalFilename == null || originalFilename.isBlank()) return "resume";
        String cleaned = originalFilename.replaceAll("[\\r\\n\\\\/\\p{Cntrl}]", "_").trim();
        return cleaned.isBlank() ? "resume" : cleaned;
    }

    public record StatusUpdateRequest(String status) {
    }
}
