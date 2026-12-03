package com.hshc.backend;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hshc.backend.employment.EmploymentApplication;
import com.hshc.backend.employment.EmploymentApplicationRepository;
import com.hshc.backend.employment.EmploymentApplicationStatus;
import com.hshc.backend.employment.AdminAuthenticationRateLimiter;
import com.hshc.backend.employment.AdminEmploymentController;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.web.client.RestTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class EmploymentApplicationTests {

    private static final Path RESUME_DIRECTORY;

    static {
        try {
            RESUME_DIRECTORY = Files.createTempDirectory("hshc-employment-test-");
        } catch (Exception ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    @DynamicPropertySource
    static void employmentProperties(DynamicPropertyRegistry registry) {
        registry.add("app.employment.resume-directory", () -> RESUME_DIRECTORY.toString());
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired EmploymentApplicationRepository repository;
    @Autowired RestTemplate recaptchaRestTemplate;
    @MockBean JavaMailSender mailSender;
    private MockRestServiceServer google;

    @AfterAll
    static void cleanResumeDirectory() throws Exception {
        try (var files = Files.list(RESUME_DIRECTORY)) {
            files.forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (Exception ex) {
                    throw new IllegalStateException(ex);
                }
            });
        }
        Files.deleteIfExists(RESUME_DIRECTORY);
    }

    @BeforeEach
    void setUpGoogle() {
        google = MockRestServiceServer.bindTo(recaptchaRestTemplate).build();
    }

    @org.junit.jupiter.api.AfterEach
    void verifyGoogle() {
        google.verify();
    }

    private void expectVerification(boolean valid) {
        google.expect(requestTo("https://www.google.com/recaptcha/api/siteverify"))
                .andExpect(method(org.springframework.http.HttpMethod.POST))
                .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.content()
                        .string(containsString("secret=test-secret-key")))
                .andRespond(withSuccess("{\"success\":" + valid + "}", MediaType.APPLICATION_JSON));
    }

    private MockMultipartHttpServletRequestBuilder validApplication() {
        return validApplication(UUID.randomUUID().toString(), null, null);
    }

    private MockMultipartHttpServletRequestBuilder validApplication(String replacedName, String replacementValue) {
        return validApplication(UUID.randomUUID().toString(), replacedName, replacementValue);
    }

    private MockMultipartHttpServletRequestBuilder validApplicationWithKey(String idempotencyKey) {
        return validApplication(idempotencyKey, null, null);
    }

    private MockMultipartHttpServletRequestBuilder validApplication(
            String idempotencyKey, String replacedName, String replacementValue) {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/employment/apply");
        request.param("firstName", parameter("firstName", "Taylor", replacedName, replacementValue));
        request.param("lastName", parameter("lastName", "Example", replacedName, replacementValue));
        request.param("email", parameter("email", "Taylor.Example@example.test", replacedName, replacementValue));
        request.param("idempotencyKey", idempotencyKey);
        request.param("phone", "302-555-0188");
        request.param("city", "Dover");
        request.param("state", "Delaware");
        request.param("zipCode", "19901");
        request.param("position", parameter("position", "Caregiver", replacedName, replacementValue));
        request.param("employmentPreference", "Part-time");
        request.param("experience", "No experience");
        request.param("availability", "Weekdays", "Weekends");
        request.param("earliestStartDate", "2027-01-15");
        request.param("ageOver18", "Yes");
        request.param("authorizedToWork", "Yes");
        request.param("reliableTransportation", "No");
        request.param("cprCertified", "No");
        request.param("firstAidCertified", "No");
        request.param("cnaCertified", "No");
        request.param("willingToScreen", "Yes");
        request.param("caregivingExperience", "Volunteer experience");
        request.param("skillsAndCertifications", "Communication");
        request.param("interestStatement", "I enjoy helping people feel comfortable.");
        request.param("additionalComments", "Please contact by email.");
        request.param("acknowledged", "true");
        request.param("recaptchaToken", parameter("recaptchaToken", "test-token", replacedName, replacementValue));
        return request;
    }

    private String parameter(String name, String defaultValue, String replacedName, String replacementValue) {
        return name.equals(replacedName) ? replacementValue : defaultValue;
    }

    private byte[] validPdf() throws Exception {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            document.addPage(new PDPage());
            document.save(output);
            return output.toByteArray();
        }
    }

    @Test
    void submitsApplicationWithoutResumeAndReturnsOnlySafeReference() throws Exception {
        expectVerification(true);
        long before = repository.count();
        mvc.perform(validApplication())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.applicationReference").value(containsString("HSHC-")))
                .andExpect(jsonPath("$.message").exists())
                .andExpect(jsonPath("$.email").doesNotExist())
                .andExpect(jsonPath("$.firstName").doesNotExist());
        EmploymentApplication saved = repository.findAllByOrderBySubmittedAtDesc().get(0);
        assertEquals(EmploymentApplicationStatus.NEW, saved.getStatus());
        assertEquals("taylor.example@example.test", saved.getEmail());
        assertEquals(before + 1, repository.count());
        var emails = org.mockito.ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender, times(2)).send(emails.capture());
        List<SimpleMailMessage> sentMessages = emails.getAllValues();
        assertTrue(sentMessages.get(0).getSubject().contains("employment application"));
        assertTrue(sentMessages.get(0).getText().contains("Hello Taylor"));
        assertTrue(sentMessages.get(1).getText().contains("Applicant: Taylor Example"));
        assertTrue(!sentMessages.get(1).getText().contains("taylor.example@example.test"));
        assertTrue(!sentMessages.get(1).getText().contains("302-555-0188"));
    }

    @Test
    void acceptsValidPdfResumeAndStoresItOutsideStaticResources() throws Exception {
        expectVerification(true);
        MockMultipartFile file = new MockMultipartFile("resume", "caregiver.pdf", "application/pdf", validPdf());
        mvc.perform(validApplication().file(file))
                .andExpect(status().isCreated());
        EmploymentApplication saved = repository.findAllByOrderBySubmittedAtDesc().get(0);
        assertEquals("application/pdf", saved.getResumeContentType());
        assertTrue(Files.isRegularFile(RESUME_DIRECTORY.resolve(saved.getResumeStorageIdentifier() + ".pdf")));
    }

    @Test
    void acceptsValidDocxResume() throws Exception {
        expectVerification(true);
        MockMultipartFile file = new MockMultipartFile("resume", "caregiver.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", validDocx());
        mvc.perform(validApplication().file(file)).andExpect(status().isCreated());
        assertEquals("application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                repository.findAllByOrderBySubmittedAtDesc().get(0).getResumeContentType());
    }

    @Test
    void rejectsMissingFieldsInvalidEmailAndInvalidOptions() throws Exception {
        mvc.perform(validApplication("firstName", ""))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").exists());
        mvc.perform(validApplication("email", "invalid"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").exists());
        mvc.perform(validApplication("position", "Manager"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").exists());
        mvc.perform(validApplication("recaptchaToken", ""))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").exists());
    }

    @Test
    void malformedMultipartApplicationReturnsBadRequest() throws Exception {
        mvc.perform(post("/api/employment/apply")
                        .contentType(MediaType.MULTIPART_FORM_DATA)
                        .content("not-a-valid-multipart-body"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    void rejectsInvalidRecaptchaBeforeStoringAnything() throws Exception {
        expectVerification(false);
        long before = repository.count();
        mvc.perform(validApplication()).andExpect(status().isBadRequest());
        assertEquals(before, repository.count());
    }

    @Test
    void rejectsUnsupportedMalformedOversizedAndPathTraversalResumes() throws Exception {
        expectVerificationCount(4, true);
        mvc.perform(validApplication().file(new MockMultipartFile("resume", "resume.exe",
                        "application/octet-stream", "not a resume".getBytes())))
                .andExpect(status().isBadRequest());
        mvc.perform(validApplication().file(new MockMultipartFile("resume", "resume.pdf",
                        "application/pdf", "%PDF-invalid".getBytes())))
                .andExpect(status().isBadRequest());
        mvc.perform(validApplication().file(new MockMultipartFile("resume", "../resume.pdf",
                        "application/pdf", validPdf())))
                .andExpect(status().isBadRequest());
        mvc.perform(validApplication().file(new MockMultipartFile("resume", "large.pdf",
                        "application/pdf", new byte[5 * 1024 * 1024 + 1])))
                .andExpect(status().isPayloadTooLarge());
    }

    @Test
    void protectsAdminEndpointsAndSupportsStatusUpdatesAndResumeDownload() throws Exception {
        expectVerification(true);
        mvc.perform(validApplication().file(new MockMultipartFile("resume", "caregiver.pdf",
                        "application/pdf", validPdf())))
                .andExpect(status().isCreated());
        EmploymentApplication saved = repository.findAllByOrderBySubmittedAtDesc().get(0);
        mvc.perform(get("/api/admin/employment")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/employment")
                        .header("X-Admin-Key", "test-admin-key-that-is-at-least-32-bytes-long"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$[0].applicationReference").exists());
        mvc.perform(post("/api/admin/employment/search")
                        .header("X-Admin-Key", "test-admin-key-that-is-at-least-32-bytes-long")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\":\"taylor.example@example.test\",\"status\":\"NEW\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$[0].email").doesNotExist());
        mvc.perform(get("/api/admin/employment/" + saved.getId())
                        .header("X-Admin-Key", "test-admin-key-that-is-at-least-32-bytes-long"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value("taylor.example@example.test"));
        mvc.perform(patch("/api/admin/employment/" + saved.getId() + "/status")
                        .header("X-Admin-Key", "test-admin-key-that-is-at-least-32-bytes-long")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"REVIEWED\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REVIEWED"));
        mvc.perform(get("/api/admin/employment/" + saved.getId() + "/resume"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/employment/" + saved.getId() + "/resume")
                        .header("X-Admin-Key", "test-admin-key-that-is-at-least-32-bytes-long"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("attachment")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().contentType("application/pdf"));
    }

    @Test
    void retriesWithTheSameIdempotencyKeyReturnTheSavedReferenceWithoutResendingEmail() throws Exception {
        expectVerification(true);
        String key = UUID.randomUUID().toString();
        long before = repository.count();

        MvcResult first = mvc.perform(validApplicationWithKey(key))
                .andExpect(status().isCreated())
                .andReturn();
        String reference = json.readTree(first.getResponse().getContentAsString())
                .get("applicationReference").asText();

        mvc.perform(validApplicationWithKey(key))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.applicationReference").value(reference));

        assertEquals(before + 1, repository.count());
        verify(mailSender, times(2)).send(any(SimpleMailMessage.class));
    }

    @Test
    void rateLimitsRepeatedInvalidAdminKeys() throws Exception {
        for (int attempt = 0; attempt < 5; attempt++) {
            mvc.perform(get("/api/admin/employment")
                            .header("X-Admin-Key", "invalid-key")
                            .with(request -> {
                                request.setRemoteAddr("192.0.2.55");
                                return request;
                            }))
                    .andExpect(status().isUnauthorized());
        }
        mvc.perform(get("/api/admin/employment")
                        .header("X-Admin-Key", "invalid-key")
                        .with(request -> {
                            request.setRemoteAddr("192.0.2.55");
                            return request;
                        }))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void refusesWeakConfiguredAdminApiKeys() {
        assertThrows(IllegalStateException.class, () ->
                new AdminEmploymentController(null, null, new AdminAuthenticationRateLimiter(), "weak-key"));
    }

    @Test
    void keepsStoredApplicationWhenMailDeliveryFails() throws Exception {
        expectVerification(true);
        doThrow(new MailSendException("mock SMTP failure")).when(mailSender).send(any(SimpleMailMessage.class));
        String idempotencyKey = UUID.randomUUID().toString();
        long before = repository.count();
        MvcResult first = mvc.perform(validApplicationWithKey(idempotencyKey))
                .andExpect(status().isCreated()).andReturn();
        String reference = json.readTree(first.getResponse().getContentAsString())
                .get("applicationReference").asText();
        mvc.perform(validApplicationWithKey(idempotencyKey))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.applicationReference").value(reference));
        assertEquals(before + 1, repository.count());
        verify(mailSender, times(2)).send(any(SimpleMailMessage.class));
    }

    @Test
    void careersRoutesAndResourcesAreServed() throws Exception {
        mvc.perform(get("/careers")).andExpect(status().isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl("/careers.html"));
        mvc.perform(get("/careers.html")).andExpect(status().isOk()).andExpect(content().string(containsString("Employment application")));
        mvc.perform(get("/careers.js")).andExpect(status().isOk());
        mvc.perform(get("/careers.css")).andExpect(status().isOk());
        mvc.perform(get("/employment-admin.js")).andExpect(status().isOk());
    }

    private void expectVerificationCount(int count, boolean valid) {
        for (int i = 0; i < count; i++) expectVerification(valid);
    }

    private byte[] validDocx() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (var zip = new java.util.zip.ZipOutputStream(output)) {
            zip.putNextEntry(new java.util.zip.ZipEntry("[Content_Types].xml"));
            zip.write(("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                    + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                    + "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
                    + "</Types>").getBytes());
            zip.closeEntry();
            zip.putNextEntry(new java.util.zip.ZipEntry("word/document.xml"));
            zip.write(("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                    + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body/></w:document>")
                    .getBytes());
            zip.closeEntry();
        }
        return output.toByteArray();
    }
}
