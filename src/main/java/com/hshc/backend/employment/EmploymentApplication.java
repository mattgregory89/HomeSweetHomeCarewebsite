package com.hshc.backend.employment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "employment_applications")
public class EmploymentApplication {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String firstName;

    @Column(nullable = false, length = 100)
    private String lastName;

    @Column(nullable = false, length = 200)
    private String email;

    @Column(length = 36, unique = true)
    private String idempotencyKey;

    @Column(nullable = false, length = 30)
    private String phone;

    @Column(nullable = false, length = 100)
    private String city;

    @Column(nullable = false, length = 50)
    private String state;

    @Column(nullable = false, length = 10)
    private String zipCode;

    @Column(nullable = false, length = 60)
    private String position;

    @Column(nullable = false, length = 30)
    private String employmentPreference;

    @Column(nullable = false, length = 30)
    private String experience;

    @Column(nullable = false, length = 200)
    private String availability;

    private LocalDate earliestStartDate;

    @Column(nullable = false, length = 5)
    private String ageOver18;

    @Column(nullable = false, length = 5)
    private String authorizedToWork;

    @Column(nullable = false, length = 5)
    private String reliableTransportation;

    @Column(nullable = false, length = 5)
    private String cprCertified;

    @Column(nullable = false, length = 5)
    private String firstAidCertified;

    @Column(nullable = false, length = 5)
    private String cnaCertified;

    @Column(nullable = false, length = 5)
    private String willingToScreen;

    @Column(length = 3000)
    private String caregivingExperience;

    @Column(length = 2000)
    private String skillsAndCertifications;

    @Column(nullable = false, length = 2000)
    private String interestStatement;

    @Column(length = 2000)
    private String additionalComments;

    @Column(nullable = false)
    private boolean acknowledged;

    @Column(length = 255)
    private String resumeOriginalFilename;

    @Column(length = 36, unique = true)
    private String resumeStorageIdentifier;

    @Column(length = 100)
    private String resumeContentType;

    private Long resumeSize;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private EmploymentApplicationStatus status = EmploymentApplicationStatus.NEW;

    @Column(nullable = false)
    private LocalDateTime submittedAt;

    @Column(nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (submittedAt == null) submittedAt = now;
        updatedAt = now;
        if (status == null) status = EmploymentApplicationStatus.NEW;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getFirstName() { return firstName; }
    public void setFirstName(String firstName) { this.firstName = firstName; }
    public String getLastName() { return lastName; }
    public void setLastName(String lastName) { this.lastName = lastName; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
    public String getState() { return state; }
    public void setState(String state) { this.state = state; }
    public String getZipCode() { return zipCode; }
    public void setZipCode(String zipCode) { this.zipCode = zipCode; }
    public String getPosition() { return position; }
    public void setPosition(String position) { this.position = position; }
    public String getEmploymentPreference() { return employmentPreference; }
    public void setEmploymentPreference(String employmentPreference) { this.employmentPreference = employmentPreference; }
    public String getExperience() { return experience; }
    public void setExperience(String experience) { this.experience = experience; }
    public String getAvailability() { return availability; }
    public void setAvailability(String availability) { this.availability = availability; }
    public LocalDate getEarliestStartDate() { return earliestStartDate; }
    public void setEarliestStartDate(LocalDate earliestStartDate) { this.earliestStartDate = earliestStartDate; }
    public String getAgeOver18() { return ageOver18; }
    public void setAgeOver18(String ageOver18) { this.ageOver18 = ageOver18; }
    public String getAuthorizedToWork() { return authorizedToWork; }
    public void setAuthorizedToWork(String authorizedToWork) { this.authorizedToWork = authorizedToWork; }
    public String getReliableTransportation() { return reliableTransportation; }
    public void setReliableTransportation(String reliableTransportation) { this.reliableTransportation = reliableTransportation; }
    public String getCprCertified() { return cprCertified; }
    public void setCprCertified(String cprCertified) { this.cprCertified = cprCertified; }
    public String getFirstAidCertified() { return firstAidCertified; }
    public void setFirstAidCertified(String firstAidCertified) { this.firstAidCertified = firstAidCertified; }
    public String getCnaCertified() { return cnaCertified; }
    public void setCnaCertified(String cnaCertified) { this.cnaCertified = cnaCertified; }
    public String getWillingToScreen() { return willingToScreen; }
    public void setWillingToScreen(String willingToScreen) { this.willingToScreen = willingToScreen; }
    public String getCaregivingExperience() { return caregivingExperience; }
    public void setCaregivingExperience(String caregivingExperience) { this.caregivingExperience = caregivingExperience; }
    public String getSkillsAndCertifications() { return skillsAndCertifications; }
    public void setSkillsAndCertifications(String skillsAndCertifications) { this.skillsAndCertifications = skillsAndCertifications; }
    public String getInterestStatement() { return interestStatement; }
    public void setInterestStatement(String interestStatement) { this.interestStatement = interestStatement; }
    public String getAdditionalComments() { return additionalComments; }
    public void setAdditionalComments(String additionalComments) { this.additionalComments = additionalComments; }
    public boolean isAcknowledged() { return acknowledged; }
    public void setAcknowledged(boolean acknowledged) { this.acknowledged = acknowledged; }
    public String getResumeOriginalFilename() { return resumeOriginalFilename; }
    public void setResumeOriginalFilename(String resumeOriginalFilename) { this.resumeOriginalFilename = resumeOriginalFilename; }
    public String getResumeStorageIdentifier() { return resumeStorageIdentifier; }
    public void setResumeStorageIdentifier(String resumeStorageIdentifier) { this.resumeStorageIdentifier = resumeStorageIdentifier; }
    public String getResumeContentType() { return resumeContentType; }
    public void setResumeContentType(String resumeContentType) { this.resumeContentType = resumeContentType; }
    public Long getResumeSize() { return resumeSize; }
    public void setResumeSize(Long resumeSize) { this.resumeSize = resumeSize; }
    public EmploymentApplicationStatus getStatus() { return status; }
    public void setStatus(EmploymentApplicationStatus status) { this.status = status; }
    public LocalDateTime getSubmittedAt() { return submittedAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
