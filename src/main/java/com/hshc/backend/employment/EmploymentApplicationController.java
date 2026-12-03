package com.hshc.backend.employment;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

@RestController
@RequestMapping("/api/employment")
public class EmploymentApplicationController {

    private final EmploymentApplicationService service;

    public EmploymentApplicationController(EmploymentApplicationService service) {
        this.service = service;
    }

    @PostMapping(value = "/apply", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, String> apply(
            @Valid @ModelAttribute EmploymentApplicationRequest request,
            @org.springframework.web.bind.annotation.RequestParam(name = "resume", required = false) MultipartFile resume) {
        String reference = service.submit(request, resume);
        return Map.of("applicationReference", reference,
                "message", "Thank you. Your application has been received.");
    }
}
