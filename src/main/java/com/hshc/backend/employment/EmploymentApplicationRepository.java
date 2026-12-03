package com.hshc.backend.employment;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface EmploymentApplicationRepository extends JpaRepository<EmploymentApplication, Long> {
    List<EmploymentApplication> findAllByOrderBySubmittedAtDesc();
}
