package com.hshc.backend.employment;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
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
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@RestController
@RequestMapping("/api/admin/employment")
public class AdminEmploymentController {

    private final EmploymentApplicationService service;
    private final ResumeStorageService resumeStorageService;
    private final AdminAuthenticationRateLimiter rateLimiter;
    private final String adminApiKey;

    public AdminEmploymentController(
            EmploymentApplicationService service,
            ResumeStorageService resumeStorageService,
            AdminAuthenticationRateLimiter rateLimiter,
            @Value("${app.admin.api-key:}") String adminApiKey) {
        this.service = service;
        this.resumeStorageService = resumeStorageService;
        this.rateLimiter = rateLimiter;
        this.adminApiKey = adminApiKey;
        if (StringUtils.hasText(adminApiKey)
                && adminApiKey.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("ADMIN_API_KEY must contain at least 32 bytes.");
        }
    }

    @ModelAttribute
    void preventAdminResponseCaching(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    }

    @GetMapping
    public ResponseEntity<List<EmploymentApplicationSummary>> list(
            @RequestHeader(name = "X-Admin-Key", required = false) String providedApiKey,
            @RequestParam(required = false) EmploymentApplicationStatus status,
            HttpServletRequest request) {
        authorize(providedApiKey, request);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.list(status, null));
    }

    @PostMapping("/search")
    public ResponseEntity<List<EmploymentApplicationSummary>> search(
            @RequestHeader(name = "X-Admin-Key", required = false) String providedApiKey,
            @Valid @RequestBody EmploymentSearchRequest search,
            HttpServletRequest request) {
        authorize(providedApiKey, request);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.list(search.status(), search.query()));
    }

    @GetMapping("/{id}")
    public ResponseEntity<EmploymentApplicationResponse> details(
            @RequestHeader(name = "X-Admin-Key", required = false) String providedApiKey,
            @PathVariable long id,
            HttpServletRequest request) {
        authorize(providedApiKey, request);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.get(id));
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<EmploymentApplicationResponse> updateStatus(
            @RequestHeader(name = "X-Admin-Key", required = false) String providedApiKey,
            @PathVariable long id,
            @RequestBody StatusUpdateRequest request,
            HttpServletRequest httpRequest) {
        authorize(providedApiKey, httpRequest);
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
            @PathVariable long id,
            HttpServletRequest request) throws IOException {
        authorize(providedApiKey, request);
        EmploymentApplication application = service.findApplication(id);
        if (application.getResumeStorageIdentifier() == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resume not found.");
        }
        byte[] content = resumeStorageService.readStored(application.getResumeStorageIdentifier(),
                application.getResumeContentType());
        String filename = safeDownloadFilename(application.getResumeOriginalFilename());
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(application.getResumeContentType()));
        headers.setContentDisposition(ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build());
        headers.set("X-Content-Type-Options", "nosniff");
        headers.setCacheControl(CacheControl.noStore());
        return ResponseEntity.ok().headers(headers).body(new ByteArrayResource(content));
    }

    private void authorize(String providedApiKey, HttpServletRequest request) {
        String clientAddress = Objects.requireNonNullElse(request.getRemoteAddr(), "unknown");
        if (!rateLimiter.isAllowed(clientAddress)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Too many unsuccessful admin authentication attempts. Try again later.");
        }
        if (!StringUtils.hasText(adminApiKey) || !StringUtils.hasText(providedApiKey)
                || !constantTimeEquals(adminApiKey, providedApiKey)) {
            rateLimiter.recordFailure(clientAddress);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid admin key.");
        }
        rateLimiter.recordSuccess(clientAddress);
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

    public record EmploymentSearchRequest(@Size(max = 200) String query, EmploymentApplicationStatus status) {
    }
}
