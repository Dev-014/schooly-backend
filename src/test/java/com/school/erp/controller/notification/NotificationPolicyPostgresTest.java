package com.school.erp.controller.notification;

import com.school.erp.entity.auth.UserRole;
import com.school.erp.security.JwtUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "SCHOOL_NOTIFICATION_TEST_JDBC", matches = "jdbc:postgresql://(127\\.0\\.0\\.1|localhost):.*")
class NotificationPolicyPostgresTest {
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> System.getenv("SCHOOL_NOTIFICATION_TEST_JDBC"));
    }

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JwtUtil jwt;

    @Test
    @Transactional
    void filtersPersistedAlertsAndBulkActionsByActiveRole() throws Exception {
        Long school = jdbc.queryForObject(
                "insert into schools (name, code) values ('Notification Test', 'NOTIFY-TEST') returning id", Long.class);
        Long user = jdbc.queryForObject(
                "insert into users (phone, status) values ('9875050455', 'ACTIVE') returning id", Long.class);
        insert(school, user, "TEACHER", "STUDENT_LEAVE_REQUESTED", "LEAVES");
        insert(school, user, "TEACHER", "HOMEWORK_SUBMITTED", "ACADEMIC");
        insert(school, user, "PARENT", "HOMEWORK_ASSIGNED", "ACADEMIC");
        insert(school, user, "ADMIN", "FEE_PAYMENT_SUCCESS", "FINANCE");

        String teacher = "Bearer " + jwt.generateAccessToken(user, school, UserRole.TEACHER);
        String admin = "Bearer " + jwt.generateAccessToken(user, school, UserRole.ADMIN);
        String parent = "Bearer " + jwt.generateAccessToken(user, school, UserRole.PARENT);

        mvc.perform(get("/api/notifications").header("Authorization", teacher).param("targetRole", "PARENT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].notificationType").value("STUDENT_LEAVE_REQUESTED"));
        mvc.perform(put("/api/notifications/read-all").header("Authorization", teacher))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.updatedCount").value(1));
        mvc.perform(get("/api/notifications/unread-count").header("Authorization", parent))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.unreadCount").value(1));
        mvc.perform(get("/api/notifications").header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(0));
    }

    private void insert(Long school, Long user, String role, String type, String category) {
        jdbc.update("""
                insert into notifications (school_id, user_id, target_role, title, message, notification_type, category)
                values (?, ?, ?, 'Alert', 'Alert', ?, ?)
                """, school, user, role, type, category);
    }
}
