package com.hshc.backend.employment;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface EmploymentApplicationRepository extends JpaRepository<EmploymentApplication, Long> {
    List<EmploymentApplication> findAllByOrderBySubmittedAtDesc();
    Optional<EmploymentApplication> findByIdempotencyKey(String idempotencyKey);
}
