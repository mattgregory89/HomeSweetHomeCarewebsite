package com.hshc.backend.employment;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public record EmploymentApplicationResponse(
        String applicationReference,
        String firstName,
        String lastName,
        String email,
        String phone,
        String city,
        String state,
        String zipCode,
        String position,
        String employmentPreference,
        String experience,
        List<String> availability,
        LocalDate earliestStartDate,
        String ageOver18,
        String authorizedToWork,
        String reliableTransportation,
        String cprCertified,
        String firstAidCertified,
        String cnaCertified,
        String willingToScreen,
        String caregivingExperience,
        String skillsAndCertifications,
        String interestStatement,
        String additionalComments,
        boolean acknowledged,
        String resumeOriginalFilename,
        String resumeContentType,
        Long resumeSize,
        EmploymentApplicationStatus status,
        LocalDateTime submittedAt,
        LocalDateTime updatedAt
) {
}
