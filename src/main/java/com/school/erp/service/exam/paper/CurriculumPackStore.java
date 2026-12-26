package com.school.erp.service.exam.paper;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.school.erp.dto.exam.paper.PaperModels.CurriculumConfig;
import com.school.erp.dto.exam.paper.PaperModels.PackSummary;
import com.school.erp.dto.exam.paper.PaperModels.Scope;
import com.school.erp.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

@Repository
@RequiredArgsConstructor
class CurriculumPackStore {
    private final JdbcClient jdbc;
    private final ObjectMapper json;

    record Pack(long id, String name, String curriculum, boolean published, CurriculumConfig configuration,
                int draft, int approved, int retired) {
        PackSummary summary() {
            return new PackSummary(id, name, published, draft, approved, retired, configuration.presets());
        }
    }
    record AcademicMatch(Integer grade, String subjectCode) {}

    private static final String PACKS = """
            select p.*, p.published_at is not null as published, counts.draft, counts.approved, counts.retired
            from paper_curriculum_packs p
            cross join lateral (
                select count(*) filter (where q.status = 'DRAFT') as draft,
                       count(*) filter (where q.status = 'APPROVED') as approved,
                       count(*) filter (where q.status = 'RETIRED') as retired
                from paper_bank_questions q where q.curriculum_pack_id = p.id
            ) counts
            """;

    long insert(String key, String name, String curriculum, CurriculumConfig configuration, long user) {
        return jdbc.sql("""
                insert into paper_curriculum_packs(pack_key, name, curriculum, configuration, author_id)
                values (:key, :name, :curriculum, cast(:config as jsonb), :user) returning id
                """).param("key", key).param("name", name).param("curriculum", curriculum)
                .param("config", write(configuration)).param("user", user).query(Long.class).single();
    }

    List<Pack> list(boolean publishedOnly) {
        return jdbc.sql(PACKS + (publishedOnly ? " where p.published_at is not null" : "") + " order by p.name")
                .query((rs, i) -> read(rs)).list();
    }

    Pack get(long id, boolean lock) {
        return jdbc.sql(PACKS + " where p.id = :id" + (lock ? " for update of p" : ""))
                .param("id", id).query((rs, i) -> read(rs)).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Curriculum package not found."));
    }

    void publish(long id, long user) {
        jdbc.sql("update paper_curriculum_packs set published_by = :user, published_at = now() where id = :id")
                .param("user", user).param("id", id).update();
    }

    AcademicMatch match(long school, Scope scope) {
        return byScope(jdbc.sql("""
                select c.grade, s.code from class c cross join subjects s
                where c.school_id = :school and s.school_id = :school and c.id = :class and s.id = :subject
                """), school, scope).query((rs, i) -> new AcademicMatch(rs.getObject("grade", Integer.class), rs.getString("code")))
                .single();
    }

    Long adopted(long school, Scope scope) {
        return byScope(jdbc.sql("""
                select curriculum_pack_id from paper_curriculum_adoptions
                where school_id = :school and class_id = :class and subject_id = :subject
                """), school, scope).query(Long.class).optional().orElse(null);
    }

    void adopt(long school, Scope scope, long pack, long actor) {
        byScope(jdbc.sql("""
                insert into paper_curriculum_adoptions(school_id, class_id, subject_id, curriculum_pack_id, configured_by)
                values (:school, :class, :subject, :pack, :actor)
                on conflict(school_id, class_id, subject_id) do update
                set curriculum_pack_id = excluded.curriculum_pack_id, configured_by = excluded.configured_by
                """), school, scope).param("pack", pack).param("actor", actor).update();
    }

    void materialize(long school, Scope scope, Pack pack, long actor) {
        byScope(jdbc.sql("""
                insert into paper_syllabus_objectives (school_id, class_id, subject_id, academic_year_id,
                    board_code, grade_code, subject_code, chapter_code, chapter_title, objective_code,
                    objective_text, source_reference, created_by)
                select :school, :class, :subject, :year, o.board_code, o.grade_code, o.subject_code,
                    o.chapter_code, o.chapter_title, o.objective_code, o.objective_text, o.source_reference, :actor
                from paper_syllabus_objectives o
                where o.school_id is null and concat_ws('/', o.board_code, o.grade_code, o.subject_code) = :curriculum
                on conflict do nothing
                """), school, scope).param("year", scope.yearId()).param("curriculum", pack.curriculum())
                .param("actor", actor).update();
    }

    private static JdbcClient.StatementSpec byScope(JdbcClient.StatementSpec statement, long school, Scope scope) {
        return statement.param("school", school).param("class", scope.classId()).param("subject", scope.subjectId());
    }

    private Pack read(ResultSet rs) throws SQLException {
        try {
            return new Pack(rs.getLong("id"), rs.getString("name"), rs.getString("curriculum"), rs.getBoolean("published"),
                    json.readValue(rs.getString("configuration"), CurriculumConfig.class),
                    rs.getInt("draft"), rs.getInt("approved"), rs.getInt("retired"));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not read curriculum package", e);
        }
    }

    private String write(CurriculumConfig configuration) {
        try {
            return json.writeValueAsString(configuration);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize curriculum package", e);
        }
    }
}
