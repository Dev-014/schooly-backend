package com.school.erp.controller.academic;

import com.school.erp.dto.academic.SubjectDirectoryItemResponse;
import com.school.erp.security.AuthFilterConfig;
import com.school.erp.security.JwtAuthenticationFilter;
import com.school.erp.service.academic.AcademicService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(
        controllers = AcademicController.class,
        excludeFilters = {
                @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = JwtAuthenticationFilter.class),
                @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = AuthFilterConfig.class)
        }
)
class AcademicControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AcademicService academicService;

    @Test
    void appendSubjectsUsesNonReplacingOperation() throws Exception {
        when(academicService.appendSubjectsToClass(any())).thenReturn(List.of());
        mockMvc.perform(post("/api/v1/academics/class-subjects/append")
                .contentType("application/json")
                .content("{\"schoolId\":4,\"classId\":3,\"academicYearId\":2,\"subjects\":[{\"subjectId\":7,\"subjectType\":\"CO_CURRICULAR\"}]}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data").isEmpty());
        verify(academicService).appendSubjectsToClass(any());
        org.mockito.Mockito.verify(academicService, org.mockito.Mockito.never()).assignSubjectsToClass(any());
    }

    @Test
    void sessionSearchPassesSchoolAndSearchTerm() throws Exception {
        when(academicService.searchAcademicYears(4L, "2026")).thenReturn(List.of());
        mockMvc.perform(get("/api/v1/academics/years").param("schoolId", "4").param("search", "2026"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
        verify(academicService).searchAcademicYears(4L, "2026");
    }

    @Test
    void classTeacherSearchPassesChosenSessionAndClass() throws Exception {
        when(academicService.getClassTeacherAssignments(4L, 2L, 3L, 5L)).thenReturn(List.of());
        mockMvc.perform(get("/api/v1/academics/class-teachers").param("schoolId", "4").param("academicYearId", "2").param("classId", "3").param("sectionId", "5"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
        verify(academicService).getClassTeacherAssignments(4L, 2L, 3L, 5L);
    }

    @Test
    void subjectSearchPassesFiltersToService() throws Exception {
        when(academicService.getSubjects(4L, "10", "Physics")).thenReturn(List.of());
        mockMvc.perform(get("/api/v1/academics/subjects").param("schoolId", "4").param("gradeLevel", "10").param("search", "Physics"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
        verify(academicService).getSubjects(4L, "10", "Physics");
    }

    @Test
    void getSubjectDirectory_ShouldReturnSubjectsList() throws Exception {
        List<SubjectDirectoryItemResponse> mockDirectory = List.of(
                new SubjectDirectoryItemResponse(
                        10L, "Mathematics", "MAT-001", "THEORY", 4, "Grade 10",
                        1L, "10", 1L, "A", "2025-2026",
                        5L, "Prakash Kala", "prakash@school.edu", "HOD", "Mathematics", "ACTIVE"
                ),
                new SubjectDirectoryItemResponse(
                        11L, "Physics", "PHY-001", "THEORY", 4, "Grade 10",
                        1L, "10", 1L, "A", "2025-2026",
                        6L, "Ritu Maltare", "ritu@school.edu", "Senior Teacher", "Science", "ACTIVE"
                )
        );

        when(academicService.getSubjectDirectory(any(), any(), any())).thenReturn(mockDirectory);

        mockMvc.perform(get("/api/v1/academics/subject-directory")
                        .param("schoolId", "1001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("success"))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data[0].subjectName").value("Mathematics"))
                .andExpect(jsonPath("$.data[0].subjectCode").value("MAT-001"))
                .andExpect(jsonPath("$.data[0].teacherName").value("Prakash Kala"))
                .andExpect(jsonPath("$.data[1].subjectName").value("Physics"));
    }
}

