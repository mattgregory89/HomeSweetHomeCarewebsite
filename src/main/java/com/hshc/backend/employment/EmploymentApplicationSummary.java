package com.hshc.backend.employment;

import java.time.LocalDateTime;

public record EmploymentApplicationSummary(
        Long id,
        String applicationReference,
        String firstName,
        String lastName,
        String position,
        EmploymentApplicationStatus status,
        LocalDateTime submittedAt,
        boolean hasResume
) {
}
