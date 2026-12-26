package com.school.erp.controller.admin.exam;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.school.erp.dto.exam.paper.PaperModels.*;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.security.JwtUtil;
import com.school.erp.service.exam.paper.PaperBatchImport;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "app.jwt.secret=question-paper-local-integration-test-only")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "SCHOOL_PAPER_TEST_JDBC", matches = "jdbc:postgresql://(127\\.0\\.0\\.1|localhost):.*")
class QuestionPaperPostgresTest {
    private static final String BASE = "/api/v1/admin/exams/papers";
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;
    @Autowired private JwtUtil jwt;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> System.getenv("SCHOOL_PAPER_TEST_JDBC"));
        properties.add("spring.datasource.username", () -> System.getenv("SCHOOL_PAPER_TEST_DB_USER"));
        properties.add("spring.datasource.password", () -> "local-test");
    }

    @Test
    @Transactional
    void curatesCentralAndLocalQuestionsAndExportsApprovedImmutableEditions() throws Exception {
        long first = school("PAPER-A");
        long second = school("PAPER-B");
        long platform = user("7771113201", null, null);
        long author = user("7771113202", first, "role_school_admin_global");
        long other = user("7771113203", second, "role_school_admin_global");
        long teacher = user("7771113204", first, "role_teacher_global");
        String central = token(platform, null, UserRole.SUPER_ADMIN);
        String admin = token(author, first, UserRole.ADMIN);
        String outsider = token(other, second, UserRole.ADMIN);
        String faculty = token(teacher, first, UserRole.TEACHER);
        Scope scope = scope(first);
        Scope outsideScope = scope(second);

        mvc.perform(get(BASE + "/catalog").header("Authorization", central))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.central").value(true));
        mvc.perform(get(BASE + "/objectives").header("Authorization", central))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(get(BASE + "/catalog").header("Authorization", faculty))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.scopes.length()").value(0));
        jdbc.update("""
                insert into user_assignments(school_id, user_id, academic_session_id, assignment_type, class_id, subject_id)
                values (?, ?, ?, 'subject_teacher', ?, ?)
                """, first, teacher, scope.yearId(), scope.classId(), scope.subjectId());
        mvc.perform(get(BASE + "/catalog").header("Authorization", faculty))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.scopes.length()").value(1));

        var anchor = new Anchor("board", "8", "math", "sets", "Set notation", "notation",
                "Interpret union and intersection.", "Board curriculum unit 3");
        long centralObjective = data(send(post(BASE + "/objectives"), central, new ObjectiveInput(null, anchor))).path("id").asLong();
        long localObjective = data(send(post(BASE + "/objectives"), admin, new ObjectiveInput(scope, anchor))).path("id").asLong();
        data(send(post(BASE + "/objectives"), outsider, new ObjectiveInput(outsideScope, anchor)));
        long centralQuestion = createApproved(central, centralObjective, Bank.CENTRAL, "central-example");
        long schoolQuestion = createApproved(admin, localObjective, Bank.SCHOOL, "school-example");
        long privateQuestion = data(send(post(BASE + "/questions"), faculty,
                new QuestionInput(localObjective, Bank.TEACHER, questionContent("private-example")))).path("id").asLong();
        data(mvc.perform(post(BASE + "/questions/{id}/review", privateQuestion).param("approve", "true").header("Authorization", admin)));
        var outsideBank = data(mvc.perform(scoped(get(BASE + "/questions"), outsideScope).header("Authorization", outsider)));
        assertThat(outsideBank).hasSize(1);
        assertThat(outsideBank.get(0).path("id").asLong()).isEqualTo(centralQuestion);

        var newYear = insert("insert into academic_years(school_id, name, display_name) values (?, '2027-28', '2027–28') returning id", first);
        var nextYear = new Scope(scope.classId(), scope.subjectId(), newYear);
        jdbc.update("insert into class_subject_assignments(school_id, class_id, subject_id, academic_year_id) values (?, ?, ?, ?)",
                first, scope.classId(), scope.subjectId(), newYear);
        data(send(post(BASE + "/objectives"), admin, new ObjectiveInput(nextYear, anchor)));
        var reusable = data(mvc.perform(scoped(get(BASE + "/questions"), nextYear)
                .param("bank", "SCHOOL").header("Authorization", admin)));
        assertThat(reusable).hasSize(1);
        assertThat(reusable.get(0).path("id").asLong()).isEqualTo(schoolQuestion);

        var blueprint = new Blueprint(scope, "board/8/math", null, "Set notation assessment", "Answer every question.",
                2, 10, 2, 21, 0, Map.of("sets", 2), Map.of(Difficulty.EASY, 2), List.of(new Rule(Type.SHORT_ANSWER, 2, 1, 0)), Map.of());
        var generated = data(send(post(BASE), admin, blueprint));
        long draftId = generated.path("paper").path("id").asLong();
        assertThat(draftId).isPositive();
        var sets = generated.path("paper").path("snapshot").path("sets");
        assertThat(List.of(questionIn(sets, 0), questionIn(sets, 1))).containsExactlyInAnyOrder(centralQuestion, schoolQuestion);
        mvc.perform(get(BASE + "/{id}/pdf", draftId).param("set", "1").header("Authorization", admin)).andExpect(status().isConflict());

        createApproved(admin, localObjective, Bank.SCHOOL, "spare-example");
        long revisedId = data(mvc.perform(post(BASE + "/{id}/replace", draftId).param("set", "1").param("number", "1")
                .header("Authorization", admin))).path("id").asLong();
        assertThat(revisedId).isGreaterThan(draftId);
        mvc.perform(get(BASE + "/{id}", draftId).header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("SUPERSEDED"));
        mvc.perform(get(BASE + "/{id}", revisedId).header("Authorization", outsider)).andExpect(status().isNotFound());
        mvc.perform(get(BASE + "/{id}", revisedId).header("Authorization", token(teacher, first, UserRole.STUDENT)))
                .andExpect(status().isForbidden());

        var approved = data(mvc.perform(post(BASE + "/{id}/approve", revisedId).header("Authorization", faculty)));
        assertThat(approved.path("status").asText()).isEqualTo("APPROVED");
        data(mvc.perform(post(BASE + "/{id}/approve", revisedId).header("Authorization", faculty)));
        assertThat(jdbc.queryForObject("select count(*) from paper_question_usage where paper_id = ?", Integer.class, revisedId)).isEqualTo(2);
        for (boolean key : List.of(false, true)) {
            byte[] bytes = mvc.perform(get(BASE + "/{id}/pdf", revisedId).param("set", "1").param("key", String.valueOf(key))
                    .header("Authorization", faculty)).andExpect(status().isOk()).andExpect(content().contentType(MediaType.APPLICATION_PDF))
                    .andReturn().getResponse().getContentAsByteArray();
            try (var document = Loader.loadPDF(bytes)) {
                var body = new PDFTextStripper().getText(document);
                assertThat(body).contains("Set notation assessment", "Question 1", "spare-example");
                if (key) assertThat(body).contains("Distinct model solution", "Marking scheme");
                else assertThat(body).doesNotContain("Distinct model solution", "Marking scheme");
            }
        }
        long used = questionIn(approved.path("snapshot").path("sets"), 0);
        mvc.perform(scoped(get(BASE + "/questions/{id}/usage", used), scope).header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].paperId").value(revisedId));
        var regenerated = data(mvc.perform(post(BASE + "/{id}/regenerate", revisedId).param("seed", "33")
                .header("Authorization", admin)));
        assertThat(regenerated.path("status").asText()).isEqualTo("INFEASIBLE");
        createApproved(admin, localObjective, Bank.SCHOOL, "new-method-example");
        var fresh = data(mvc.perform(post(BASE + "/{id}/regenerate", revisedId).param("seed", "33")
                .header("Authorization", admin))).path("paper");
        assertThat(fresh.path("previousId").asLong()).isEqualTo(revisedId);
        assertThat(fresh.path("status").asText()).isEqualTo("DRAFT");
        var freshSets = fresh.path("snapshot").path("sets");
        assertThat(List.of(questionIn(freshSets, 0), questionIn(freshSets, 1)))
                .doesNotContain(questionIn(approved.path("snapshot").path("sets"), 0),
                        questionIn(approved.path("snapshot").path("sets"), 1));
    }

    @Test
    @Transactional
    void importsChecksPublishesAndRunsTheCbsePilot() throws Exception {
        long school = school("PAPER-CBSE");
        long platform = user("7771113210", null, null);
        long adminId = user("7771113211", school, "role_school_admin_global");
        long facultyId = user("7771113212", school, "role_teacher_global");
        String central = token(platform, null, UserRole.SUPER_ADMIN);
        String admin = token(adminId, school, UserRole.ADMIN);
        String teacher = token(facultyId, school, UserRole.TEACHER);
        long grade = insert("insert into class(school_id, name, grade) values (?, 'Class XI', 11) returning id", school);
        long subject = insert("insert into subjects(school_id, name, code) values (?, 'Physics', '042') returning id", school);
        long year = insert("insert into academic_years(school_id, name, display_name) values (?, '2026-27', '2026–27') returning id", school);
        var scope = new Scope(grade, subject, year);
        jdbc.update("insert into class_subject_assignments(school_id, class_id, subject_id, academic_year_id) values (?, ?, ?, ?)",
                school, grade, subject, year);
        jdbc.update("""
                insert into user_assignments(school_id, user_id, academic_session_id, assignment_type, class_id, subject_id)
                values (?, ?, ?, 'subject_teacher', ?, ?)
                """, school, facultyId, year, grade, subject);
        byte[] packageJson = Files.readAllBytes(Path.of("content/paper-curricula/cbse-class-11-physics-mechanics-2026-27.json"));
        var draft = data(mvc.perform(post(BASE + "/central-packs").header("Authorization", central)
                .contentType(MediaType.APPLICATION_JSON).content(packageJson)));
        long pack = draft.path("id").asLong();
        assertThat(draft.path("draft").asInt()).isEqualTo(69);
        assertThat(draft.path("approved").asInt()).isZero();
        assertThat(data(mvc.perform(scoped(get(BASE + "/quick-setup"), scope).header("Authorization", teacher)))
                .path("packs")).isEmpty();

        var capacity = data(mvc.perform(get(BASE + "/central-packs/{id}/check", pack).param("includeDrafts", "true")
                .header("Authorization", central)));
        assertThat(capacity).hasSize(2).allSatisfy(check -> {
            assertThat(check.path("status").asText()).isIn("FEASIBLE", "OPTIMAL");
            assertThat(check.path("possibleAlternative").asBoolean()).isTrue();
            assertThat(check.path("spareSlots").asInt()).isPositive();
        });

        // Simulate completed editorial review in the isolated integration fixture.
        jdbc.update("""
                update paper_bank_questions set status = 'APPROVED', reviewed_at = now(), reviewed_by = ?
                where curriculum_pack_id = ?
                """, platform, pack);
        data(mvc.perform(post(BASE + "/central-packs/{id}/publish", pack).header("Authorization", central)));
        var setup = data(mvc.perform(scoped(get(BASE + "/quick-setup"), scope).header("Authorization", admin)));
        assertThat(setup.path("activeId").isNull()).isTrue();
        assertThat(setup.path("packs")).hasSize(1);
        data(send(post(BASE + "/quick-setup"), admin, new AdoptCurriculum(scope, pack)));

        var first = data(send(post(BASE + "/quick"), teacher, new QuickGenerate(scope, "mechanics-40", null, 1, null)));
        var paper = first.path("paper");
        var slots = paper.path("snapshot").path("sets").get(0);
        assertThat(slots).hasSize(19);
        assertThat(paper.path("snapshot").path("blueprint").path("total").asInt()).isEqualTo(40);
        assertThat(slots).anySatisfy(slot -> assertThat(slot.path("questions")).hasSize(2));

        var next = data(send(post(BASE + "/quick"), teacher, new QuickGenerate(scope, "mechanics-40", null, 2, paper.path("id").asLong())));
        assertThat(next.path("paper").path("snapshot").path("sets").get(0)).isNotEqualTo(slots);
    }

    @Test
    @Transactional
    void approvesOnlySelectedReviewableDraftsAcrossPages() throws Exception {
        long curatorId = user("7771113229", null, null);
        String curator = token(curatorId, null, UserRole.SUPER_ADMIN);
        var anchor = new Anchor("cbse", "11", "physics", "motion", "Motion", "speed", "Calculate speed", "Unit 1");
        long objective = data(send(post(BASE + "/objectives"), curator, new ObjectiveInput(null, anchor))).path("id").asLong();
        var ids = new java.util.ArrayList<Long>();
        for (int i = 0; i < 52; i++) {
            var input = new QuestionInput(objective, Bank.CENTRAL, questionContent("bulk-" + i));
            ids.add(data(send(post(BASE + "/questions"), curator, input)).path("id").asLong());
        }
        long retired = ids.remove(0);
        data(mvc.perform(post(BASE + "/questions/{id}/review", retired).param("approve", "false").header("Authorization", curator)));
        var selection = data(mvc.perform(get(BASE + "/questions/reviewable").header("Authorization", curator)));
        assertThat(selection).hasSize(51);
        var invalid = new QuestionApproval(null, List.of(ids.get(0), retired));
        send(post(BASE + "/questions/approve"), curator, invalid).andExpect(status().isConflict());
        assertThat(data(mvc.perform(get(BASE + "/questions/reviewable").header("Authorization", curator)))).hasSize(51);
        var request = new QuestionApproval(null, ids);
        assertThat(data(send(post(BASE + "/questions/approve"), curator, request)).asInt()).isEqualTo(51);
        assertThat(data(send(post(BASE + "/questions/approve"), curator, request)).asInt()).isEqualTo(51);
        assertThat(data(mvc.perform(get(BASE + "/questions/reviewable").header("Authorization", curator)))).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from paper_bank_questions where reviewed_by = ? and status = 'APPROVED'",
                Integer.class, curatorId)).isEqualTo(51);
    }

    @Test
    @Transactional
    void previewsCsvAndJsonImportsAndRequiresCorrectedTopicBeforeSaving() throws Exception {
        long school = school("PAPER-IMPORT-A");
        long other = school("PAPER-IMPORT-B");
        long adminId = user("7771113220", school, "role_school_admin_global");
        long outsideId = user("7771113221", other, "role_school_admin_global");
        long teacherId = user("7771113222", school, "role_teacher_global");
        String admin = token(adminId, school, UserRole.ADMIN);
        String outsider = token(outsideId, other, UserRole.ADMIN);
        String teacher = token(teacherId, school, UserRole.TEACHER);
        Scope scope = scope(school);
        Scope outsideScope = scope(other);
        String imports = BASE + "/imports";
        String curriculum = "cbse/8/math-2026-27";

        var csv = new org.springframework.mock.web.MockMultipartFile("file", "syllabus.csv", "text/csv", """
                chapter,chapter_title,topic,topic_text,reference
                sets,Sets,union,"Define union, using examples",Unit 1
                sets,Sets,intersection,Find intersection,Unit 1
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var parsed = data(mvc.perform(multipart(imports + "/file").file(csv).header("Authorization", admin)));
        assertThat(parsed).hasSize(2);
        assertThat(parsed.get(0).path("fields").path("topic_text").asText()).isEqualTo("Define union, using examples");
        var rows = json.readerForListOf(PaperBatchImport.Row.class).<List<PaperBatchImport.Row>>readValue(parsed);
        var preview = new PaperBatchImport.Batch(scope, curriculum, null, false, rows);
        assertThat(data(send(post(imports + "/syllabus"), admin, preview)).path("saved").asInt()).isZero();
        assertThat(data(mvc.perform(scoped(get(BASE + "/objectives"), scope).header("Authorization", admin)))).isEmpty();
        var save = new PaperBatchImport.Batch(scope, curriculum, null, true, rows);
        send(post(imports + "/syllabus"), teacher, save).andExpect(status().isForbidden());
        assertThat(data(send(post(imports + "/syllabus"), admin, save)).path("saved").asInt()).isEqualTo(2);
        assertThat(data(send(post(imports + "/syllabus"), admin, save)).path("saved").asInt()).isZero();
        var objectives = data(mvc.perform(scoped(get(BASE + "/objectives"), scope).header("Authorization", admin)));
        long objectiveId = objectives.get(0).path("id").asLong();

        var file = new org.springframework.mock.web.MockMultipartFile("file", "questions.json", "application/json", """
                {"rows":[{"chapter":"sets","topic":"typo","prompt":"Explain the union.","answer":"All elements in either set.",
                 "type":"Short answer","kind":"Conceptual","difficulty":"Easy","marks":2,"minutes":3,
                 "template":"union","criterion":"Explain membership in either set."}]}
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var parsedQuestions = data(mvc.perform(multipart(imports + "/file").file(file).header("Authorization", admin)));
        var fields = json.convertValue(parsedQuestions.get(0).path("fields"), new TypeReference<Map<String, Object>>() {});
        var missing = new PaperBatchImport.Batch(scope, curriculum, Bank.SCHOOL, false,
                List.of(new PaperBatchImport.Row(1, null, fields)));
        assertThat(data(send(post(imports + "/questions"), admin, missing)).path("rows").get(0).path("error").asText())
                .contains("Confirm a topic");

        var selected = new PaperBatchImport.Row(1, objectiveId, fields);
        var foreign = new PaperBatchImport.Batch(outsideScope, curriculum, Bank.SCHOOL, true, List.of(selected));
        assertThat(data(send(post(imports + "/questions"), outsider, foreign)).path("saved").asInt()).isZero();
        var invalid = new java.util.HashMap<>(fields);
        invalid.put("marks", 0);
        var mixed = new PaperBatchImport.Batch(scope, curriculum, Bank.SCHOOL, true,
                List.of(selected, new PaperBatchImport.Row(2, objectiveId, invalid)));
        assertThat(data(send(post(imports + "/questions"), admin, mixed)).path("saved").asInt()).isZero();
        assertThat(data(mvc.perform(scoped(get(BASE + "/questions"), scope).header("Authorization", admin)))).isEmpty();

        var corrected = new PaperBatchImport.Batch(scope, curriculum, Bank.SCHOOL, true, List.of(selected));
        assertThat(data(send(post(imports + "/questions"), admin, corrected)).path("saved").asInt()).isEqualTo(1);
        var duplicate = data(send(post(imports + "/questions"), admin, corrected));
        assertThat(duplicate.path("saved").asInt()).isZero();
        assertThat(duplicate.path("rows").get(0).path("error").asText()).contains("already exists");
        var bank = data(mvc.perform(scoped(get(BASE + "/questions"), scope).header("Authorization", admin)));
        assertThat(bank).hasSize(1);
        assertThat(bank.get(0).path("status").asText()).isEqualTo("DRAFT");
    }

    @Test
    @Transactional
    void centralPilotRequiresSyllabusWithoutSchoolAcademics() throws Exception {
        long curatorId = user("7771113223", null, null);
        String curator = token(curatorId, null, UserRole.SUPER_ADMIN);
        var catalog = data(mvc.perform(get(BASE + "/catalog").header("Authorization", curator)));
        var subjects = catalog.path("centralPilot").path("subjects");
        assertThat(subjects).hasSize(2);
        assertThat(subjects.get(0).path("subjectLabel").asText()).isEqualTo("Physics-I");
        assertThat(subjects.get(1).path("subjectLabel").asText()).isEqualTo("Physics-2");
        String bankKey = subjects.get(0).path("bankKey").asText();
        String syllabusKey = subjects.get(0).path("syllabusKey").asText();
        String secondBank = subjects.get(1).path("bankKey").asText();
        String secondSyllabus = subjects.get(1).path("syllabusKey").asText();
        assertThat(bankKey).isNotEqualTo(secondBank);
        assertThat(syllabusKey).isNotEqualTo(secondSyllabus);
        assertThat(catalog.path("scopes")).isEmpty();
        assertThat(data(mvc.perform(get(BASE + "/objectives").header("Authorization", curator)))).isEmpty();

        var fields = Map.<String, Object>of("type", "SHORT_ANSWER", "kind", "CONCEPTUAL", "difficulty", "EASY",
                "marks", 1, "minutes", 2, "prompt", "What is acceleration?", "answer", "Rate of change of velocity.",
                "criterion", "State the rate of change of velocity.", "template", "acceleration-definition");
        var rows = List.of(new PaperBatchImport.Row(1, null, fields));
        send(post(BASE + "/imports/questions"), curator,
                new PaperBatchImport.Batch(new Scope(1L, 2L, 3L), bankKey, Bank.CENTRAL, true, rows))
                .andExpect(status().isBadRequest());
        send(post(BASE + "/imports/questions"), curator,
                new PaperBatchImport.Batch(null, syllabusKey, Bank.CENTRAL, true, rows)).andExpect(status().isBadRequest());
        var batch = new PaperBatchImport.Batch(null, bankKey, Bank.CENTRAL, true, rows);
        send(post(BASE + "/imports/questions"), curator, batch).andExpect(status().isBadRequest());
        assertThat(data(mvc.perform(get(BASE + "/questions").header("Authorization", curator)))).isEmpty();

        var record = new PaperBatchImport.Row(1, null, Map.of("chapter", "motion", "chapter_title", "Motion",
                "topic", "speed", "topic_text", "Compare speed and velocity.", "reference", "CBSE Physics syllabus"));
        var outsidePilot = new PaperBatchImport.Batch(null, "other/11/physics", null, false, List.of(record));
        send(post(BASE + "/imports/syllabus"), curator, outsidePilot).andExpect(status().isBadRequest());
        var selectedPilot = new PaperBatchImport.Batch(null, syllabusKey, null, true, List.of(record));
        assertThat(data(send(post(BASE + "/imports/syllabus"), curator, selectedPilot)).path("saved").asInt()).isEqualTo(1);

        var secondSubject = new PaperBatchImport.Batch(null, secondSyllabus, null, true, List.of(record));
        assertThat(data(send(post(BASE + "/imports/syllabus"), curator, secondSubject)).path("saved").asInt()).isEqualTo(1);
        var manual = new QuestionInput(null, Bank.CENTRAL, questionContent("manual"), secondBank);
        var created = data(send(post(BASE + "/questions"), curator, manual));
        assertThat(created.path("bankKey").asText()).isEqualTo(secondBank);
        var scope = new PaperBatchImport.Batch(new Scope(1L, 2L, 3L), syllabusKey, null, false, List.of(record));
        send(post(BASE + "/imports/syllabus"), curator, scope).andExpect(status().isBadRequest());
        var objectives = data(mvc.perform(get(BASE + "/objectives").header("Authorization", curator)));
        var linkedRows = List.of(new PaperBatchImport.Row(1, objectives.get(0).path("id").asLong(), fields));
        var linked = new PaperBatchImport.Batch(null, bankKey, Bank.CENTRAL, true, linkedRows);
        var result = data(send(post(BASE + "/imports/questions"), curator, linked));
        assertThat(result.path("saved").asInt()).isZero();
        assertThat(result.path("rows").get(0).path("error").asText()).contains("selected subject and chapter");

        long firstTopic = objectives.get(1).path("id").asLong();
        long otherSubject = objectives.get(0).path("id").asLong();
        var input = new java.util.HashMap<>(fields);
        input.put("chapter", "Motion");
        input.put("topic", "Compare  speed and velocity.");
        var preview = new PaperBatchImport.Batch(null, bankKey, Bank.CENTRAL, false,
                List.of(new PaperBatchImport.Row(1, null, input)));
        var checked = data(send(post(BASE + "/imports/questions/preview"), curator, preview));
        assertThat(checked.path("saved").asInt()).isZero();
        assertThat(checked.path("rows").get(0).path("match").asText()).isEqualTo("EXACT");
        assertThat(checked.path("rows").get(0).path("objectiveId").asLong()).isEqualTo(firstTopic);
        assertThat(data(send(post(BASE + "/imports/questions"), curator, batch)).path("saved").asInt()).isZero();
        var mapped = new PaperBatchImport.Batch(null, bankKey, Bank.CENTRAL, true,
                List.of(new PaperBatchImport.Row(1, firstTopic, input)));
        assertThat(data(send(post(BASE + "/imports/questions"), curator, mapped)).path("saved").asInt()).isEqualTo(1);
        assertThat(data(send(post(BASE + "/imports/questions"), curator, mapped)).path("saved").asInt()).isZero();
        var secondBatch = new PaperBatchImport.Batch(null, secondBank, Bank.CENTRAL, true,
                List.of(new PaperBatchImport.Row(1, otherSubject, input)));
        assertThat(data(send(post(BASE + "/imports/questions"), curator, secondBatch)).path("saved").asInt()).isEqualTo(1);
        var question = data(mvc.perform(get(BASE + "/questions").header("Authorization", curator))).get(0);
        assertThat(question.path("status").asText()).isEqualTo("DRAFT");
        assertThat(question.path("objective").path("id").asLong()).isPositive();
        var chapterRows = List.of(new PaperBatchImport.Row(1, firstTopic, Map.of("content", questionContent("chapter"))));
        var chapterBatch = new PaperBatchImport.Batch(null, bankKey, Bank.CENTRAL, true, chapterRows, "motion", null);
        assertThat(data(send(post(BASE + "/imports/questions"), curator, chapterBatch)).path("saved").asInt()).isEqualTo(1);
        var topicRows = List.of(new PaperBatchImport.Row(1, firstTopic, Map.of("content", questionContent("topic"))));
        for (var invalid : List.of(
                new PaperBatchImport.Batch(null, secondBank, Bank.CENTRAL, true, topicRows, "motion", firstTopic),
                new PaperBatchImport.Batch(null, bankKey, Bank.CENTRAL, true, topicRows, "other", firstTopic),
                new PaperBatchImport.Batch(null, bankKey, Bank.CENTRAL, true, topicRows, "motion", otherSubject))) {
            var rejected = data(send(post(BASE + "/imports/questions"), curator, invalid));
            assertThat(rejected.path("saved").asInt()).isZero();
            assertThat(rejected.path("rows").get(0).path("error").asText()).contains("selected subject and chapter");
        }
        var topicBatch = new PaperBatchImport.Batch(null, bankKey, Bank.CENTRAL, true, topicRows, "motion", firstTopic);
        assertThat(data(send(post(BASE + "/imports/questions"), curator, topicBatch)).path("saved").asInt()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from paper_bank_questions where objective_id = ?", Integer.class, firstTopic)).isEqualTo(3);

        long id = question.path("id").asLong();
        var approved = data(mvc.perform(post(BASE + "/questions/{id}/review", id)
                .param("approve", "true").header("Authorization", curator)));
        assertThat(approved.path("status").asText()).isEqualTo("APPROVED");
        assertThat(approved.path("objective").path("id").asLong()).isPositive();
    }

    private long createApproved(String token, long objective, Bank bank, String template) throws Exception {
        long id = data(send(post(BASE + "/questions"), token, new QuestionInput(objective, bank, questionContent(template)))).path("id").asLong();
        data(mvc.perform(post(BASE + "/questions/{id}/review", id).param("approve", "true").header("Authorization", token)));
        return id;
    }

    private Content questionContent(String template) {
        return new Content(Type.SHORT_ANSWER, Kind.CONCEPTUAL, Difficulty.EASY, 2, 4, template, "",
                "Explain the union in " + template + ".", "Distinct model solution.",
                List.of(new Rubric("Identify the combined elements.", 2)), List.of(), null);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String token, Object payload) throws Exception {
        return mvc.perform(request.header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(payload)));
    }

    private JsonNode data(ResultActions result) throws Exception {
        return json.readTree(result.andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray()).path("data");
    }

    private static long questionIn(JsonNode sets, int set) {
        return sets.get(set).get(0).path("questions").get(0).path("id").asLong();
    }

    private static MockHttpServletRequestBuilder scoped(MockHttpServletRequestBuilder request, Scope scope) {
        return request.param("classId", scope.classId().toString()).param("subjectId", scope.subjectId().toString())
                .param("yearId", scope.yearId().toString());
    }

    private String token(long user, Long school, UserRole role) {
        return "Bearer " + jwt.generateAccessToken(user, school, role);
    }

    private long school(String code) {
        long id = insert("insert into schools(code, name, status) values (?, ?, 'ACTIVE') returning id", code, code);
        jdbc.update("insert into school_module_access(school_id, module_id, enabled) select ?, id, true from platform_modules where code = 'EXAMS_RESULTS'", id);
        return id;
    }

    private long user(String phone, Long school, String role) {
        long id = insert("insert into users(phone, status) values (?, 'ACTIVE') returning id", phone);
        if (role != null) jdbc.update("insert into user_role_mappings(school_id, user_id, role_id) values (?, ?, ?)", school, id, role);
        return id;
    }

    private Scope scope(long school) {
        long grade = insert("insert into class(school_id, name, grade) values (?, 'Grade 8', 8) returning id", school);
        long subject = insert("insert into subjects(school_id, name, code) values (?, 'Mathematics', 'MATH') returning id", school);
        long year = insert("insert into academic_years(school_id, name, display_name) values (?, '2026-27', '2026–27') returning id", school);
        jdbc.update("insert into class_subject_assignments(school_id, class_id, subject_id, academic_year_id) values (?, ?, ?, ?)",
                school, grade, subject, year);
        return new Scope(grade, subject, year);
    }

    private long insert(String sql, Object... parameters) {
        return jdbc.queryForObject(sql, Long.class, parameters);
    }
}
