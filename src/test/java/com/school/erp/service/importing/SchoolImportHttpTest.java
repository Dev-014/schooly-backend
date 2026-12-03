package com.school.erp.service.importing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.security.JwtUtil;
import com.school.erp.service.onboarding.OnboardingDraftService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "SCHOOL_IMPORT_TEST_JDBC",
        matches = "jdbc:postgresql://127[.]0[.]0[.]1:[0-9]+/schooly_import_test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"app.school-import.poll-interval-ms=50", "app.school-import.enabled=true",
                      "app.school-import.allowed-schools="})
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SchoolImportHttpTest {
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtUtil jwt;
    @Autowired ObjectMapper json;
    @Autowired OnboardingDraftService onboarding;
    @Autowired EntityManager entityManager;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> System.getenv("SCHOOL_IMPORT_TEST_JDBC"));
        properties.add("spring.datasource.username", () -> "import_test");
        properties.add("spring.datasource.password", () -> "");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "none");
    }

    @Test
    void twoAuthorizedActorsShareAQueuedImportAcrossRealHttpRequests() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        long school = jdbc.queryForObject("INSERT INTO schools (name, code, status) VALUES (?, ?, 'ACTIVE') RETURNING id",
                Long.class, "Synthetic import pilot", "import-http-" + suffix);
        long admin = user(school, "role_school_admin_global", "1" + suffix);
        long operator = user(null, "role_super_admin_global", "2" + suffix);
        long unrelated = user(null, "role_school_admin_global", "3" + suffix);
        String adminJwt = jwt.generateAccessToken(admin, school, UserRole.ADMIN);
        String operatorJwt = jwt.generateAccessToken(operator, null, UserRole.SUPER_ADMIN);
        String unrelatedJwt = jwt.generateAccessToken(unrelated, school + 1L, UserRole.ADMIN);
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        String path = "/api/v1/schools/" + school + "/imports";
        try {
            assertEquals(401, request(client, path + "/datasets", null, null, null).statusCode());
            assertEquals(403, request(client, path + "/datasets", unrelatedJwt, null, null).statusCode());
            String boundary = "schooly-test-boundary";
            String body = part(boundary, "dataset", "CLASSES_AND_SECTIONS")
                    + part(boundary, "version", "1")
                    + "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"classes.csv\"\r\n"
                    + "Content-Type: text/csv\r\n\r\nclass_name,grade,section_name,room_number,capacity\r\n"
                    + "Synthetic Grade 7,7,A,,40\r\n--" + boundary + "--\r\n";
            var upload = request(client, path + "/jobs", operatorJwt, "multipart/form-data; boundary=" + boundary, body);
            assertEquals(202, upload.statusCode(), upload.body());
            JsonNode pending = json.readTree(upload.body()).path("data");
            assertEquals("VALIDATION_QUEUED", pending.path("status").asText());
            long jobId = pending.path("id").asLong();
            var duplicate = request(client, path + "/jobs", adminJwt, "multipart/form-data; boundary=" + boundary, body);
            assertEquals(202, duplicate.statusCode(), duplicate.body());
            assertEquals(jobId, json.readTree(duplicate.body()).path("data").path("id").asLong());
            String jobPath = path + "/jobs/" + jobId;
            var ready = awaitStatus(client, jobPath, adminJwt, "READY_TO_CONFIRM");
            String overlappingBody = body.replace("Synthetic Grade 7,7,A,,40", "Synthetic Grade 7,7,A,,40\r\n,,,,");
            var overlap = request(client, path + "/jobs", adminJwt, "multipart/form-data; boundary=" + boundary, overlappingBody);
            assertEquals(202, overlap.statusCode(), overlap.body());
            String overlapPath = path + "/jobs/" + json.readTree(overlap.body()).path("data").path("id").asLong();
            var overlapReady = awaitStatus(client, overlapPath, operatorJwt, "READY_TO_CONFIRM");
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM class WHERE school_id = ?", Integer.class, school));
            String confirmation = json.createObjectNode().put("revision", ready.path("preview").path("revision").asText()).toString();
            var confirm = request(client, jobPath + "/confirm", adminJwt, "application/json", confirmation);
            assertEquals(202, confirm.statusCode(), confirm.body());
            assertEquals("COMMIT_QUEUED", json.readTree(confirm.body()).path("data").path("status").asText());
            var completed = awaitStatus(client, jobPath, operatorJwt, "COMPLETED");
            var repeated = request(client, jobPath + "/confirm", operatorJwt, "application/json", confirmation);
            assertEquals(202, repeated.statusCode(), repeated.body());
            assertEquals(completed, json.readTree(repeated.body()).path("data"));
            String overlapConfirmation = json.createObjectNode()
                    .put("revision", overlapReady.path("preview").path("revision").asText()).toString();
            assertEquals(202, request(client, overlapPath + "/confirm", operatorJwt, "application/json",
                    overlapConfirmation).statusCode());
            var failed = awaitStatus(client, overlapPath, adminJwt, "FAILED");
            assertTrue(failed.path("message").asText().contains("changed since preview"));
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM sections WHERE school_id = ?", Integer.class, school));
            assertEquals(admin, jdbc.queryForObject("SELECT confirmed_by FROM data_import_jobs WHERE job_id = ?", Long.class, jobId));
            assertEquals(operator, jdbc.queryForObject("SELECT uploaded_by FROM data_import_jobs WHERE job_id = ?", Long.class, jobId));
        } finally {
            jdbc.update("DELETE FROM data_import_jobs WHERE school_id = ?", school);
            jdbc.update("DELETE FROM sections WHERE school_id = ?", school);
            jdbc.update("DELETE FROM class WHERE school_id = ?", school);
            jdbc.update("DELETE FROM user_role_mappings WHERE user_id IN (?, ?, ?)", admin, operator, unrelated);
            jdbc.update("DELETE FROM users WHERE id IN (?, ?, ?)", admin, operator, unrelated);
            jdbc.update("DELETE FROM schools WHERE id = ?", school);
        }
    }

    @Test
    @Transactional
    void archivedPrototypeFailuresDoNotPreventActivation() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String code = "import-activation-" + suffix;
        long school = jdbc.queryForObject("""
                INSERT INTO schools (name, code, status) VALUES ('Synthetic activation pilot', ?, 'DRAFT') RETURNING id
                """, Long.class, code);
        String setup = json.createObjectNode()
                .put("schoolCode", code)
                .put("schoolName", "Synthetic activation pilot")
                .put("portalLoginPhone", "4" + suffix)
                .put("portalLoginEmail", "synthetic-" + suffix + "@example.test")
                .toString();
        jdbc.update("""
                INSERT INTO onboarding_drafts (school_id, status, current_step, step4_data)
                VALUES (?, 'DRAFT', 6, ?)
                """, school, setup);
        jdbc.update("""
                INSERT INTO data_import_jobs (school_id, category, file_name, status, failed_records)
                VALUES (?, 'students', 'prototype.csv', 'FAILED', 5)
                """, school);
        assertEquals("ACTIVE", onboarding.activateSchool(school).draft().status());
        entityManager.flush();
        assertEquals("ACTIVE", jdbc.queryForObject("SELECT status FROM schools WHERE id = ?", String.class, school));
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM data_import_jobs WHERE school_id = ? AND template_version IS NULL
                """, Integer.class, school));
    }

    private long user(Long school, String role, String phone) {
        long id = jdbc.queryForObject("INSERT INTO users (phone, status) VALUES (?, 'ACTIVE') RETURNING id", Long.class, phone);
        jdbc.update("INSERT INTO user_role_mappings (school_id, user_id, role_id) VALUES (?, ?, ?)", school, id, role);
        return id;
    }

    private JsonNode awaitStatus(HttpClient client, String path, String token, String status) throws Exception {
        Instant deadline = Instant.now().plusSeconds(10);
        JsonNode value;
        do {
            var response = request(client, path, token, null, null);
            assertEquals(200, response.statusCode(), response.body());
            value = json.readTree(response.body()).path("data");
            if (status.equals(value.path("status").asText())) return value;
            assertNotEquals("FAILED", value.path("status").asText(), value.toString());
            Thread.sleep(100);
        } while (Instant.now().isBefore(deadline));
        return fail("Timed out waiting for " + status + ": " + value);
    }

    private HttpResponse<String> request(HttpClient client, String path, String token, String contentType, String body)
            throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(5));
        if (token != null) builder.header("Authorization", "Bearer " + token);
        if (body != null) builder.header("Content-Type", contentType).POST(HttpRequest.BodyPublishers.ofString(body));
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private String part(String boundary, String name, String value) {
        return "--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n" + value + "\r\n";
    }
}
