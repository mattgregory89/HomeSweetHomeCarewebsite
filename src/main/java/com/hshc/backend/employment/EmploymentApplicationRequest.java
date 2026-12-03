package com.hshc.backend.employment;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public record EmploymentApplicationRequest(
        @NotBlank @Size(max = 100) String firstName,
        @NotBlank @Size(max = 100) String lastName,
        @NotBlank @Email @Size(max = 200) String email,
        @NotBlank @Pattern(regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-[89aAbB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$")
        String idempotencyKey,
        @NotBlank @Pattern(regexp = "^[+()0-9 .-]{7,30}$", message = "Please enter a valid phone number.") String phone,
        @NotBlank @Size(max = 100) String city,
        @NotBlank @Size(max = 50) String state,
        @NotBlank @Pattern(regexp = "^\\d{5}(-\\d{4})?$", message = "Please enter a valid ZIP code.") String zipCode,
        @NotBlank @Size(max = 60) String position,
        @NotBlank @Size(max = 30) String employmentPreference,
        @NotBlank @Size(max = 30) String experience,
        @NotEmpty @Size(max = 6) List<@NotBlank @Size(max = 30) String> availability,
        @Pattern(regexp = "^$|^\\d{4}-\\d{2}-\\d{2}$", message = "Please enter a valid start date.") String earliestStartDate,
        @NotBlank @Size(max = 5) String ageOver18,
        @NotBlank @Size(max = 5) String authorizedToWork,
        @NotBlank @Size(max = 5) String reliableTransportation,
        @NotBlank @Size(max = 5) String cprCertified,
        @NotBlank @Size(max = 5) String firstAidCertified,
        @NotBlank @Size(max = 5) String cnaCertified,
        @NotBlank @Size(max = 5) String willingToScreen,
        @Size(max = 3000) String caregivingExperience,
        @Size(max = 2000) String skillsAndCertifications,
        @NotBlank @Size(max = 2000) String interestStatement,
        @Size(max = 2000) String additionalComments,
        @NotNull @AssertTrue(message = "Please confirm the applicant acknowledgment.") Boolean acknowledged,
        @NotBlank(message = "Please complete reCAPTCHA.") @Size(max = 4096) String recaptchaToken
) {
}
