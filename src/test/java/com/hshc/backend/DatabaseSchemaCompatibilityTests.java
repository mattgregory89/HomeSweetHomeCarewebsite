package com.hshc.backend;

import com.hshc.backend.employment.EmploymentApplication;
import com.hshc.backend.employment.EmploymentApplicationRepository;
import com.hshc.backend.employment.EmploymentApplicationStatus;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.RestTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
class DatabaseSchemaCompatibilityTests {

    private static final Path DATABASE;
    private static final Path RESUME_DIRECTORY;

    static {
        try {
            DATABASE = Files.createTempFile("hshc-schema-compatibility-", ".db");
            RESUME_DIRECTORY = Files.createTempDirectory("hshc-schema-compatibility-resumes-");
            createExistingContactSchema();
        } catch (Exception ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> "jdbc:sqlite:" + DATABASE);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "update");
        registry.add("app.employment.resume-directory", () -> RESUME_DIRECTORY.toString());
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired EmploymentApplicationRepository employmentRepository;
    @Autowired RestTemplate recaptchaRestTemplate;
    @MockBean JavaMailSender mailSender;
    private MockRestServiceServer google;

    @BeforeEach
    void setUpGoogle() {
        google = MockRestServiceServer.bindTo(recaptchaRestTemplate).build();
    }

    @org.junit.jupiter.api.AfterEach
    void verifyGoogle() {
        google.verify();
    }

    @AfterAll
    static void removeFixture() throws Exception {
        Files.deleteIfExists(Path.of(DATABASE + "-wal"));
        Files.deleteIfExists(Path.of(DATABASE + "-shm"));
        Files.deleteIfExists(DATABASE);
        Files.deleteIfExists(RESUME_DIRECTORY);
    }

    @Test
    void upgradesExistingContactDatabaseAndPreservesDataAcrossApplicationRestart() throws Exception {
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM collected_data", Integer.class));
        assertEquals("Fictional Existing Customer",
                jdbc.queryForObject("SELECT full_name FROM collected_data WHERE id = 41", String.class));
        assertEquals("existing@example.test",
                jdbc.queryForObject("SELECT email FROM collected_data WHERE id = 41", String.class));
        assertEquals("Existing fixture inquiry.",
                jdbc.queryForObject("SELECT message FROM collected_data WHERE id = 41", String.class));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'employment_applications'",
                Integer.class));

        expectVerification();
        expectVerification();
        mvc.perform(post("/api/collected-data").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"Fictional New Customer","email":"new@example.test",
                                 "phone":"555-0104","message":"Please call about care.",
                                 "recaptchaToken":"fixture-token"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.confirmationEmailSent").value(true));

        mvc.perform(multipart("/api/employment/apply")
                        .param("firstName", "Fictional")
                        .param("lastName", "Applicant")
                        .param("email", "applicant@example.test")
                        .param("idempotencyKey", UUID.randomUUID().toString())
                        .param("phone", "302-555-0105")
                        .param("city", "Dover")
                        .param("state", "Delaware")
                        .param("zipCode", "19901")
                        .param("position", "Caregiver")
                        .param("employmentPreference", "Part-time")
                        .param("experience", "No experience")
                        .param("availability", "Weekdays")
                        .param("earliestStartDate", "")
                        .param("ageOver18", "Yes")
                        .param("authorizedToWork", "Yes")
                        .param("reliableTransportation", "No")
                        .param("cprCertified", "No")
                        .param("firstAidCertified", "No")
                        .param("cnaCertified", "No")
                        .param("willingToScreen", "Yes")
                        .param("caregivingExperience", "")
                        .param("skillsAndCertifications", "")
                        .param("interestStatement", "I enjoy helping people.")
                        .param("additionalComments", "")
                        .param("acknowledged", "true")
                        .param("recaptchaToken", "fixture-token"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.applicationReference").exists());

        EmploymentApplication saved = employmentRepository.findAllByOrderBySubmittedAtDesc().get(0);
        mvc.perform(patch("/api/admin/employment/" + saved.getId() + "/status")
                        .header("X-Admin-Key", "test-admin-key-that-is-at-least-32-bytes-long")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"REVIEWED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REVIEWED"));
        assertEquals("ok", jdbc.queryForObject("PRAGMA integrity_check", String.class));
        assertEquals("Fictional Existing Customer",
                jdbc.queryForObject("SELECT full_name FROM collected_data WHERE id = 41", String.class));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM collected_data", Integer.class));
        assertEquals("existing@example.test",
                jdbc.queryForObject("SELECT email FROM collected_data WHERE id = 41", String.class));
        assertEquals("Existing fixture inquiry.",
                jdbc.queryForObject("SELECT message FROM collected_data WHERE id = 41", String.class));
        assertEquals(EmploymentApplicationStatus.REVIEWED,
                employmentRepository.findById(saved.getId()).orElseThrow().getStatus());

        new SpringApplicationBuilder(HomeSweetHomeCareBackendApplication.class)
                .web(WebApplicationType.NONE)
                .run("--spring.datasource.url=jdbc:sqlite:" + DATABASE,
                        "--spring.jpa.hibernate.ddl-auto=update",
                        "--app.admin.api-key=test-admin-key-that-is-at-least-32-bytes-long",
                        "--app.employment.resume-directory=" + RESUME_DIRECTORY)
                .close();

        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM collected_data", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM employment_applications", Integer.class));
        assertEquals("ok", jdbc.queryForObject("PRAGMA integrity_check", String.class));
        assertEquals("existing@example.test",
                jdbc.queryForObject("SELECT email FROM collected_data WHERE id = 41", String.class));
    }

    private void expectVerification() {
        google.expect(requestTo("https://www.google.com/recaptcha/api/siteverify"))
                .andExpect(method(org.springframework.http.HttpMethod.POST))
                .andRespond(withSuccess("{\"success\":true}", MediaType.APPLICATION_JSON));
    }

    private static void createExistingContactSchema() throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + DATABASE);
             var statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE collected_data (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        full_name VARCHAR(150) NOT NULL,
                        email VARCHAR(200) NOT NULL,
                        phone VARCHAR(50),
                        message VARCHAR(2000) NOT NULL,
                        submitted_at TIMESTAMP NOT NULL
                    )
                    """);
            try (var insert = connection.prepareStatement("""
                    INSERT INTO collected_data(id, full_name, email, phone, message, submitted_at)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """)) {
                insert.setLong(1, 41);
                insert.setString(2, "Fictional Existing Customer");
                insert.setString(3, "existing@example.test");
                insert.setString(4, "555-0103");
                insert.setString(5, "Existing fixture inquiry.");
                insert.setTimestamp(6, Timestamp.valueOf(LocalDateTime.of(2025, 1, 2, 3, 4)));
                insert.executeUpdate();
            }
        }
    }
}
