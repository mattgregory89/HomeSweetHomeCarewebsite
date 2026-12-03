package com.hshc.backend.employment;

import com.hshc.backend.collecteddata.EmailValidationService;
import com.hshc.backend.collecteddata.RecaptchaService;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class EmploymentApplicationService {

    private static final Logger logger = LoggerFactory.getLogger(EmploymentApplicationService.class);
    private static final Set<String> POSITIONS = Set.of(
            "Caregiver", "Home Care Aide", "Companion Caregiver", "Certified Nursing Assistant (CNA)", "Other");
    private static final Set<String> PREFERENCES = Set.of("Full-time", "Part-time", "PRN / As needed", "Flexible");
    private static final Set<String> EXPERIENCES = Set.of(
            "No experience", "Less than one year", "1–3 years", "3–5 years", "More than five years",
            "1-3 years", "3-5 years");
    private static final Set<String> AVAILABILITIES = Set.of(
            "Weekdays", "Weekends", "Day shifts", "Evening shifts", "Overnight shifts", "Holidays");
    private static final Set<String> YES_NO = Set.of("Yes", "No");

    private final EmploymentApplicationRepository repository;
    private final RecaptchaService recaptchaService;
    private final EmailValidationService emailValidationService;
    private final ResumeStorageService resumeStorageService;
    private final EmploymentEmailService emailService;

    public EmploymentApplicationService(
            EmploymentApplicationRepository repository,
            RecaptchaService recaptchaService,
            EmailValidationService emailValidationService,
            ResumeStorageService resumeStorageService,
            EmploymentEmailService emailService) {
        this.repository = repository;
        this.recaptchaService = recaptchaService;
        this.emailValidationService = emailValidationService;
        this.resumeStorageService = resumeStorageService;
        this.emailService = emailService;
    }

    public String submit(EmploymentApplicationRequest request, MultipartFile resume) {
        validateValues(request);
        EmploymentApplication existing = repository.findByIdempotencyKey(request.idempotencyKey()).orElse(null);
        if (existing != null) {
            return reference(existing.getId());
        }
        if (!recaptchaService.isValid(request.recaptchaToken())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Please complete reCAPTCHA again before submitting your application.");
        }

        ResumeStorageService.ValidatedResume validatedResume =
                resume != null && !resume.isEmpty() ? resumeStorageService.validate(resume) : null;
        ResumeStorageService.StoredResume storedResume = null;
        EmploymentApplication saved;
        try {
            EmploymentApplication application = toEntity(request);
            if (validatedResume != null) {
                storedResume = resumeStorageService.store(validatedResume);
                application.setResumeOriginalFilename(validatedResume.originalFilename());
                application.setResumeStorageIdentifier(storedResume.identifier());
                application.setResumeContentType(validatedResume.contentType());
                application.setResumeSize(validatedResume.size());
            }
            saved = repository.saveAndFlush(application);
        } catch (RuntimeException ex) {
            if (storedResume != null) {
                resumeStorageService.deleteStored(storedResume.identifier());
            }
            if (ex instanceof DataIntegrityViolationException) {
                EmploymentApplication concurrentSubmission =
                        repository.findByIdempotencyKey(request.idempotencyKey()).orElse(null);
                if (concurrentSubmission != null) {
                    return reference(concurrentSubmission.getId());
                }
            }
            if (ex instanceof ResponseStatusException responseStatusException) {
                throw responseStatusException;
            }
            logger.error("Employment application processing failed ({})", ex.getClass().getSimpleName());
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "We could not complete your application. Please try again later.");
        }
        emailService.sendApplicantConfirmation(saved);
        emailService.sendBusinessNotification(saved);
        return reference(saved.getId());
    }

    public List<EmploymentApplicationSummary> list(EmploymentApplicationStatus status, String query) {
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        return repository.findAllByOrderBySubmittedAtDesc().stream()
                .filter(application -> status == null || application.getStatus() == status)
                .filter(application -> needle.isEmpty() || containsSearchTerm(application, needle))
                .map(this::toSummary)
                .toList();
    }

    public EmploymentApplicationResponse get(long id) {
        return toResponse(findApplication(id));
    }

    public EmploymentApplication updateStatus(long id, EmploymentApplicationStatus status) {
        EmploymentApplication application = findApplication(id);
        application.setStatus(status);
        return repository.save(application);
    }

    public EmploymentApplication findApplication(long id) {
        return repository.findById(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Application not found."));
    }

    private void validateValues(EmploymentApplicationRequest request) {
        try {
            UUID key = UUID.fromString(request.idempotencyKey());
            if (key.version() != 4 || !key.toString().equalsIgnoreCase(request.idempotencyKey())) {
                throw new IllegalArgumentException("Invalid idempotency key.");
            }
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Please refresh the application and try again.");
        }
        String normalizedEmail = request.email() == null ? "" : request.email().trim();
        if (!emailValidationService.isValid(normalizedEmail)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Please enter a valid email address.");
        }
        if (!POSITIONS.contains(request.position())
                || !PREFERENCES.contains(request.employmentPreference())
                || !EXPERIENCES.contains(request.experience())
                || request.availability() == null
                || request.availability().isEmpty()
                || request.availability().stream().anyMatch(value -> !AVAILABILITIES.contains(value))
                || !allYesNo(request.ageOver18(), request.authorizedToWork(), request.reliableTransportation(),
                        request.cprCertified(), request.firstAidCertified(), request.cnaCertified(), request.willingToScreen())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Please select valid employment application options.");
        }
        if (request.phone() == null || request.phone().replaceAll("\\D", "").length() < 7) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Please enter a valid phone number.");
        }
        if (request.earliestStartDate() != null && !request.earliestStartDate().isBlank()) {
            try {
                LocalDate.parse(request.earliestStartDate());
            } catch (DateTimeParseException ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Please enter a valid start date.");
            }
        }
        if (!StringUtils.hasText(request.firstName()) || !StringUtils.hasText(request.lastName())
                || !StringUtils.hasText(request.city()) || !StringUtils.hasText(request.state())
                || !StringUtils.hasText(request.zipCode())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Please complete all required fields.");
        }
    }

    private boolean allYesNo(String... values) {
        for (String value : values) {
            if (!YES_NO.contains(value)) return false;
        }
        return true;
    }

    private EmploymentApplication toEntity(EmploymentApplicationRequest request) {
        EmploymentApplication application = new EmploymentApplication();
        application.setFirstName(request.firstName().trim());
        application.setLastName(request.lastName().trim());
        application.setEmail(request.email().trim().toLowerCase(Locale.ROOT));
        application.setIdempotencyKey(request.idempotencyKey());
        application.setPhone(request.phone().trim());
        application.setCity(request.city().trim());
        application.setState(request.state().trim());
        application.setZipCode(request.zipCode().trim());
        application.setPosition(request.position());
        application.setEmploymentPreference(request.employmentPreference());
        application.setExperience(request.experience());
        application.setAvailability(String.join(",", request.availability()));
        application.setEarliestStartDate(request.earliestStartDate() == null || request.earliestStartDate().isBlank()
                ? null : LocalDate.parse(request.earliestStartDate()));
        application.setAgeOver18(request.ageOver18());
        application.setAuthorizedToWork(request.authorizedToWork());
        application.setReliableTransportation(request.reliableTransportation());
        application.setCprCertified(request.cprCertified());
        application.setFirstAidCertified(request.firstAidCertified());
        application.setCnaCertified(request.cnaCertified());
        application.setWillingToScreen(request.willingToScreen());
        application.setCaregivingExperience(emptyToNull(request.caregivingExperience()));
        application.setSkillsAndCertifications(emptyToNull(request.skillsAndCertifications()));
        application.setInterestStatement(request.interestStatement().trim());
        application.setAdditionalComments(emptyToNull(request.additionalComments()));
        application.setAcknowledged(Boolean.TRUE.equals(request.acknowledged()));
        application.setStatus(EmploymentApplicationStatus.NEW);
        return application;
    }

    private String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private boolean containsSearchTerm(EmploymentApplication application, String needle) {
        return (application.getFirstName() + " " + application.getLastName()).toLowerCase(Locale.ROOT).contains(needle)
                || application.getEmail().toLowerCase(Locale.ROOT).contains(needle)
                || application.getPosition().toLowerCase(Locale.ROOT).contains(needle)
                || reference(application.getId()).toLowerCase(Locale.ROOT).contains(needle);
    }

    private EmploymentApplicationSummary toSummary(EmploymentApplication application) {
        return new EmploymentApplicationSummary(application.getId(), reference(application.getId()), application.getFirstName(),
                application.getLastName(), application.getPosition(), application.getStatus(),
                application.getSubmittedAt(), application.getResumeStorageIdentifier() != null);
    }

    private EmploymentApplicationResponse toResponse(EmploymentApplication application) {
        List<String> availability = application.getAvailability() == null || application.getAvailability().isBlank()
                ? List.of() : List.of(application.getAvailability().split(","));
        return new EmploymentApplicationResponse(reference(application.getId()), application.getFirstName(),
                application.getLastName(), application.getEmail(), application.getPhone(), application.getCity(),
                application.getState(), application.getZipCode(), application.getPosition(),
                application.getEmploymentPreference(), application.getExperience(), availability,
                application.getEarliestStartDate(), application.getAgeOver18(), application.getAuthorizedToWork(),
                application.getReliableTransportation(), application.getCprCertified(), application.getFirstAidCertified(),
                application.getCnaCertified(), application.getWillingToScreen(), application.getCaregivingExperience(),
                application.getSkillsAndCertifications(), application.getInterestStatement(),
                application.getAdditionalComments(), application.isAcknowledged(), application.getResumeOriginalFilename(),
                application.getResumeContentType(), application.getResumeSize(), application.getStatus(),
                application.getSubmittedAt(), application.getUpdatedAt());
    }

    public static String reference(Long id) {
        return id == null ? "HSHC-PENDING" : "HSHC-" + String.format("%06d", id);
    }
}
