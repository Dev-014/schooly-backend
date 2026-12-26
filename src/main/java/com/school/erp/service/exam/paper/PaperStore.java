package com.school.erp.service.exam.paper;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.school.erp.dto.exam.paper.PaperModels.*;
import com.school.erp.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

@Repository
@RequiredArgsConstructor
class PaperStore {
    private final JdbcClient jdbc;
    private final ObjectMapper json;

    record BankRow(Question question, Long schoolId, Scope scope, Long packId) {}
    record Edition(long id, String status, long authorId, Long previousId, Snapshot snapshot) {}

    private static final String OBJECTIVES = """
            select o.*, o.id as local_objective from paper_syllabus_objectives o
            """;
    private static final String BANK = """
            select o.*, q.id as question_id, q.bank, q.status, q.origin, q.author_id, q.content,
                   o.id as local_objective, q.curriculum_pack_id, q.standalone_curriculum, coalesce(u.uses, 0) as uses
            from paper_bank_questions q left join paper_syllabus_objectives o on o.id = q.objective_id
            left join lateral (
                 select count(*)::integer as uses from paper_question_usage h
                 join paper_editions p on p.id = h.paper_id
                 where h.question_id = q.id and p.school_id = :school
            ) u on true
            """;
    private static final String SCOPE = "o.school_id = :school and o.class_id = :class and o.subject_id = :subject and o.academic_year_id = :year";
    private static final String PAPER_SCOPE = "school_id = :school and class_id = :class and subject_id = :subject and academic_year_id = :year";
    private static final String ANCHOR_MATCH = """
            o.board_code = local.board_code and o.grade_code = local.grade_code and o.subject_code = local.subject_code
            and o.chapter_code = local.chapter_code and o.objective_code = local.objective_code
            """;
    private static final String REUSABLE_SCOPE = """
            (o.school_id is null or (o.school_id = local.school_id and o.class_id = local.class_id
                and o.subject_id = local.subject_id))
            """;
    private static final String APPROVED_MATCH = """
            q.status = 'APPROVED' and (q.bank <> 'TEACHER' or q.author_id = :actor) and exists (
              select 1 from paper_syllabus_objectives local
              where local.school_id = :school and local.class_id = :class and local.subject_id = :subject
                and local.academic_year_id = :year and
            """ + ANCHOR_MATCH + " and " + REUSABLE_SCOPE + ")";

    private static final String PUBLISHED_QUESTION = """
            (q.curriculum_pack_id is null or exists (
                select 1 from paper_curriculum_packs pack where pack.id = q.curriculum_pack_id and pack.published_at is not null
            ))
            """;

    void lockBatch(Long school, Scope scope) {
        String key = scope == null ? "central" : school + "/" + scope.classId() + "/" + scope.subjectId() + "/" + scope.yearId();
        jdbc.sql("select 1 from pg_advisory_xact_lock(hashtextextended(:key, 0))")
                .param("key", "schooly-paper-import/" + key).query(Integer.class).single();
    }

    List<String> importPrompts(Long school, Scope scope, long actor, Bank bank, String curriculum, String linkedCurriculum) {
        var statement = jdbc.sql("""
                select q.content->>'prompt' from paper_bank_questions q
                left join paper_syllabus_objectives o on o.id = q.objective_id
                where q.bank = :bank and q.status <> 'RETIRED'
                and (q.bank <> 'TEACHER' or q.author_id = :actor)
                and (q.standalone_curriculum = :curriculum
                    or concat_ws('/', o.board_code, o.grade_code, o.subject_code) = :linkedCurriculum)
                and
                """ + (school == null ? " o.school_id is null" : SCOPE))
                .param("bank", bank.name()).param("actor", actor).param("curriculum", curriculum)
                .param("linkedCurriculum", linkedCurriculum);
        return (school == null ? statement : scoped(statement, school, scope)).query(String.class).list();
    }

    List<ScopeOption> scopes(long school, long actor, boolean schoolWide) {
        return jdbc.sql("""
                select distinct a.class_id, a.subject_id, a.academic_year_id, c.name as class_name,
                     s.name as subject_name, coalesce(y.display_name, y.name) as year_name
                from class_subject_assignments a
                join class c on c.id = a.class_id and c.school_id = a.school_id
                join subjects s on s.id = a.subject_id and s.school_id = a.school_id
                join academic_years y on y.id = a.academic_year_id and y.school_id = a.school_id
                where a.school_id = :school and a.status = 'ACTIVE' and s.status = 'ACTIVE'
                  and (:schoolWide or exists (
                      select 1 from timetable_entries t join staff st on st.id = t.teacher_id and st.school_id = t.school_id
                      where t.school_id = a.school_id and t.class_id = a.class_id and t.subject_id = a.subject_id
                        and t.academic_year_id = a.academic_year_id and t.status = 'ACTIVE' and st.user_id = :actor
                  ) or exists (
                      select 1 from user_assignments u
                      where u.school_id = a.school_id and u.user_id = :actor and u.assignment_type = 'subject_teacher'
                        and u.class_id = a.class_id and u.subject_id = a.subject_id and u.academic_session_id = a.academic_year_id
                        and u.is_active and (u.effective_from is null or u.effective_from <= now())
                        and (u.effective_to is null or u.effective_to >= now())
                  ))
                order by year_name desc, class_name, subject_name
                """).param("school", school).param("actor", actor).param("schoolWide", schoolWide)
                .query((rs, i) -> scopeOption(rs)).list();
    }

    List<ExamOption> exams(long school, Scope scope) {
        return scoped(jdbc.sql("""
                select e.id, e.name from exam_setups e
                join exam_terms t on t.id = e.term_id and t.school_id = e.school_id
                join exam_subject_configs s on s.exam_setup_id = e.id and s.school_id = e.school_id
                where e.school_id = :school and t.academic_year_id = :year and s.subject_id = :subject
                  and exists (select 1 from exam_applicabilities a where a.exam_setup_id = e.id
                    and a.school_id = e.school_id and a.class_id = :class)
                order by e.name
                """), school, scope).query((rs, i) -> new ExamOption(rs.getLong("id"), rs.getString("name"))).list();
    }

    String schoolName(long school) {
        return jdbc.sql("select name from schools where id = :school").param("school", school).query(String.class).single();
    }

    List<Objective> objectives(Long school, Scope scope) {
        var statement = jdbc.sql(OBJECTIVES + " where " + (school == null ? "o.school_id is null" : SCOPE)
                + " order by board_code, grade_code, subject_code, chapter_code, objective_code");
        return (school == null ? statement : scoped(statement, school, scope)).query((rs, i) -> objective(rs)).list();
    }

    List<Objective> centralObjectives(String curriculum) {
        return jdbc.sql(OBJECTIVES + """
                where o.school_id is null
                  and (cast(:curriculum as text) is null or concat_ws('/', o.board_code, o.grade_code, o.subject_code) = :curriculum)
                order by board_code, grade_code, subject_code, chapter_code, objective_code
                """).param("curriculum", curriculum).query((rs, i) -> objective(rs)).list();
    }

    BankCapacity centralCapacity(String curriculum) {
        var chapters = new java.util.LinkedHashMap<String, Integer>();
        var difficulty = new java.util.EnumMap<Difficulty, Integer>(Difficulty.class);
        var kinds = new java.util.EnumMap<Kind, Integer>(Kind.class);
        var rules = new java.util.TreeMap<String, TypeMarkCount>();
        final int[] total = {0};

        jdbc.sql("""
                select o.chapter_code,
                       q.content->>'difficulty' as diff,
                       q.content->>'kind' as kind,
                       q.content->>'type' as qtype,
                       (q.content->>'marks')::int as marks,
                       count(*)::int as cnt
                from paper_bank_questions q
                join paper_syllabus_objectives o on o.id = q.objective_id
                where o.school_id is null and q.bank = 'CENTRAL' and q.status = 'APPROVED'
                  and concat_ws('/', o.board_code, o.grade_code, o.subject_code) = :curriculum
                group by o.chapter_code, q.content->>'difficulty', q.content->>'kind', q.content->>'type', (q.content->>'marks')::int
                order by o.chapter_code, qtype, marks
                """).param("curriculum", curriculum).query(rs -> {
            int cnt = rs.getInt("cnt");
            total[0] += cnt;
            chapters.merge(rs.getString("chapter_code"), cnt, Integer::sum);
            difficulty.merge(Difficulty.valueOf(rs.getString("diff")), cnt, Integer::sum);
            kinds.merge(Kind.valueOf(rs.getString("kind")), cnt, Integer::sum);
            Type type = Type.valueOf(rs.getString("qtype"));
            int marks = rs.getInt("marks");
            String key = type.name() + ":" + marks;
            rules.merge(key, new TypeMarkCount(type, marks, cnt),
                    (a, b) -> new TypeMarkCount(a.type(), a.marks(), a.count() + b.count()));
        });

        return new BankCapacity(total[0], chapters, difficulty, kinds, new java.util.ArrayList<>(rules.values()));
    }

    List<BankRow> centralApprovedQuestions(long school, String curriculum, String chapter, Long objectiveId, int page) {
        return jdbc.sql(BANK + """
                where o.school_id is null and q.bank = 'CENTRAL' and q.status = 'APPROVED'
                  and (cast(:curriculum as text) is null or concat_ws('/', o.board_code, o.grade_code, o.subject_code) = :curriculum)
                  and (cast(:chapter as text) is null or o.chapter_code = :chapter)
                  and (cast(:objectiveId as bigint) is null or o.id = :objectiveId)
                order by q.id desc limit 51 offset :offset
                """).param("school", school).param("curriculum", curriculum).param("chapter", chapter)
                .param("objectiveId", objectiveId).param("offset", 50L * page)
                .query((rs, i) -> bankRow(rs)).list();
    }

    List<Question> centralCandidates(long school, Blueprint blueprint) {
        return jdbc.sql("""
                select o.*, o.id as local_objective, q.id as question_id, q.bank,
                    q.status, q.origin, q.author_id, q.content, q.standalone_curriculum, coalesce(u.uses, 0) as uses
                from paper_syllabus_objectives o
                join paper_bank_questions q on q.objective_id = o.id
                left join lateral (
                    select count(*)::integer as uses, max(p.reviewed_at) as last_use from paper_question_usage h
                    join paper_editions p on p.id = h.paper_id
                    where h.question_id = q.id and p.school_id = :school
                ) u on true
                where o.school_id is null and q.bank = 'CENTRAL' and q.status = 'APPROVED'
                    and concat_ws('/', o.board_code, o.grade_code, o.subject_code) = :curriculum
                    and o.chapter_code in (:chapters)
                    and (:days = 0 or u.last_use is null or u.last_use < now() - make_interval(days => :days))
                order by coalesce(u.uses, 0), q.id
                limit 1201
                """).param("school", school).param("curriculum", blueprint.curriculum())
                .param("chapters", blueprint.chapters().keySet()).param("days", blueprint.avoidDays())
                .query((rs, i) -> question(rs)).list();
    }

    BankRow bankRow(Long school, long id, boolean lock) {
        return jdbc.sql(BANK + """
                where q.id = :id and o.school_id is not distinct from cast(:school as bigint)
                """ + (lock ? " for update of q" : ""))
                .param("school", school).param("id", id).query((rs, i) -> bankRow(rs)).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Question not found."));
    }

    BankRow visibleQuestion(Long school, Scope scope, long actor, boolean admin, long id) {
        return visibleBank(school, scope, actor, admin, """
                and q.id = :id
                """).param("id", id).query((rs, i) -> bankRow(rs)).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Question not found."));
    }

    List<BankRow> visibleQuestions(Long school, Scope scope, long actor, boolean admin, int page, Bank bank, String status) {
        return visibleBank(school, scope, actor, admin, """
                and (cast(:bank as text) is null or q.bank = :bank)
                and (cast(:status as text) is null or q.status = :status)
                order by q.id desc limit 51 offset :offset
                """).param("bank", bank == null ? null : bank.name()).param("status", status)
                .param("offset", 50L * page).query((rs, i) -> bankRow(rs)).list();
    }

    List<BankRow> visibleDrafts(Long school, Scope scope, long actor, boolean admin, Bank bank) {
        return visibleBank(school, scope, actor, admin, """
                and q.status = 'DRAFT' and (cast(:bank as text) is null or q.bank = :bank)
                order by q.id
                """).param("bank", bank == null ? null : bank.name()).query((rs, i) -> bankRow(rs)).list();
    }

    List<BankRow> lockQuestions(Long school, Scope scope, long actor, boolean admin, List<Long> ids) {
        return visibleBank(school, scope, actor, admin, """
                and q.id in (:ids) order by q.id for update of q
                """).param("ids", ids).query((rs, i) -> bankRow(rs)).list();
    }

    private JdbcClient.StatementSpec visibleBank(Long school, Scope scope, long actor, boolean admin, String suffix) {
        if (school == null) return jdbc.sql(BANK + " where o.school_id is null " + suffix).param("school", null);
        return scoped(jdbc.sql(BANK + " where ((" + SCOPE + """
                  and (q.bank = 'SCHOOL' or q.author_id = :actor or :admin))
                  or (
                """ + APPROVED_MATCH + " and " + PUBLISHED_QUESTION + ")) " + suffix), school, scope).param("actor", actor).param("admin", admin);
    }

    List<Question> candidates(long school, long actor, Blueprint blueprint) {
        return scoped(jdbc.sql("""
                select local.*, local.id as local_objective, q.id as question_id, q.bank,
                    q.status, q.origin, q.author_id, q.content, q.standalone_curriculum, coalesce(u.uses, 0) as uses
                from paper_syllabus_objectives local
                join paper_syllabus_objectives o on (
                """ + ANCHOR_MATCH + " and " + REUSABLE_SCOPE + """
                )
                join paper_bank_questions q on q.objective_id = o.id
                left join lateral (
                    select count(*)::integer as uses, max(p.reviewed_at) as last_use from paper_question_usage h
                    join paper_editions p on p.id = h.paper_id
                    where h.question_id = q.id and p.school_id = :school
                ) u on true
                where local.school_id = :school and local.class_id = :class and local.subject_id = :subject
                    and local.academic_year_id = :year and q.status = 'APPROVED'
                    and (q.bank <> 'TEACHER' or q.author_id = :actor)
                    and concat_ws('/', local.board_code, local.grade_code, local.subject_code) = :curriculum
                    and local.chapter_code in (:chapters)
                    and
                """ + PUBLISHED_QUESTION + """
                    and (:days = 0 or u.last_use is null or u.last_use < now() - make_interval(days => :days))
                order by coalesce(u.uses, 0), q.id
                limit 1201
                """), school, blueprint.scope()).param("actor", actor).param("curriculum", blueprint.curriculum())
                .param("chapters", blueprint.chapters().keySet()).param("days", blueprint.avoidDays())
                .query((rs, i) -> question(rs)).list();
    }

    Objective objectiveForWrite(Long school, long id) {
        return jdbc.sql(OBJECTIVES + " where o.id = :id and o.school_id is not distinct from cast(:school as bigint)")
                .param("school", school).param("id", id).query((rs, i) -> objective(rs)).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Syllabus objective not found."));
    }

    Scope objectiveScope(long school, long id) {
        return jdbc.sql(OBJECTIVES + " where o.id = :id and o.school_id = :school")
                .param("school", school).param("id", id).query((rs, i) -> scope(rs)).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Syllabus objective not found."));
    }

    long insertObjective(Long school, Scope scope, Anchor a, long user) {
        return jdbc.sql("""
                insert into paper_syllabus_objectives (school_id, class_id, subject_id, academic_year_id,
                     board_code, grade_code, subject_code, chapter_code, chapter_title, objective_code,
                     objective_text, source_reference, created_by)
                values (:school, :class, :subject, :year, :board, :grade, :subjectCode, :chapter, :chapterTitle,
                     :objective, :text, :reference, :user) returning id
                """).param("school", school).param("class", scope == null ? null : scope.classId())
                .param("subject", scope == null ? null : scope.subjectId()).param("year", scope == null ? null : scope.yearId())
                .param("board", a.board()).param("grade", a.grade()).param("subjectCode", a.subject())
                .param("chapter", a.chapter()).param("chapterTitle", a.chapterTitle()).param("objective", a.objective())
                .param("text", a.objectiveText()).param("reference", a.reference()).param("user", user)
                .query(Long.class).single();
    }

    long insertQuestion(QuestionInput input, long actor, String origin) {
        return jdbc.sql("""
                insert into paper_bank_questions (objective_id, standalone_curriculum, bank, author_id, origin, content)
                values (:objective, :standalone, :bank, :actor, :origin, cast(:content as jsonb)) returning id
                """).param("objective", input.objectiveId()).param("standalone", input.objectiveId() == null ? input.bankKey() : null).param("bank", input.bank().name()).param("actor", actor)
                .param("origin", origin).param("content", encode(input.content())).query(Long.class).single();
    }

    List<Question> centralPackQuestions(long id, boolean includeDrafts) {
        return jdbc.sql(BANK + """
                where o.school_id is null and q.curriculum_pack_id = :id
                  and (q.status = 'APPROVED' or (:includeDrafts and q.status = 'DRAFT'))
                order by q.id
                """).param("school", null).param("id", id).param("includeDrafts", includeDrafts)
                .query((rs, i) -> question(rs)).list();
    }

    long insertPackQuestion(long pack, String key, QuestionInput input, long actor) {
        return jdbc.sql("""
                insert into paper_bank_questions (objective_id, bank, author_id, content, curriculum_pack_id, pack_item_key)
                values (:objective, 'CENTRAL', :actor, cast(:content as jsonb), :pack, :key) returning id
                """).param("objective", input.objectiveId()).param("actor", actor).param("content", encode(input.content()))
                .param("pack", pack).param("key", key).query(Long.class).single();
    }

    void updateQuestion(long id, QuestionInput input) {
        jdbc.sql("""
                update paper_bank_questions set objective_id = :objective, standalone_curriculum = :standalone,
                    bank = :bank, content = cast(:content as jsonb) where id = :id
                """).param("objective", input.objectiveId()).param("standalone", input.objectiveId() == null ? input.bankKey() : null).param("bank", input.bank().name())
                .param("content", encode(input.content())).param("id", id).update();
    }

    void attachLinkedQuestionToPack(long id) {
        jdbc.sql("""
                update paper_bank_questions q
                set curriculum_pack_id = p.id, pack_item_key = 'bank-item-' || q.id
                from paper_syllabus_objectives o
                join paper_curriculum_packs p on p.curriculum = concat_ws('/', o.board_code, o.grade_code, o.subject_code)
                where q.id = :id and q.objective_id = o.id and o.school_id is null
                  and q.bank = 'CENTRAL' and q.curriculum_pack_id is null
                """).param("id", id).update();
    }

    void reviewQuestion(long id, long actor, String status) {
        reviewQuestions(List.of(id), actor, status);
    }

    void reviewQuestions(List<Long> ids, long actor, String status) {
        jdbc.sql("""
                update paper_bank_questions set status = :status, reviewed_by = :actor, reviewed_at = now() where id in (:ids)
                """).param("status", status).param("actor", actor).param("ids", ids).update();
    }

    List<PaperSummary> papers(long school, Scope scope, int page) {
        return scoped(jdbc.sql("""
                select id, title, status, created_at::text as created, previous_id from paper_editions where
                """ + PAPER_SCOPE + " order by id desc limit 51 offset :offset"), school, scope).param("offset", page * 50L)
                .query((rs, i) -> new PaperSummary(rs.getLong("id"), rs.getString("title"), rs.getString("status"),
                        rs.getString("created"), rs.getObject("previous_id", Long.class))).list();
    }

    List<PaperSummary> centralPapers(long school, String curriculum, int page) {
        return jdbc.sql("""
                select id, title, status, created_at::text as created, previous_id from paper_editions
                where school_id = :school and class_id is null and curriculum = :curriculum
                order by id desc limit 51 offset :offset
                """).param("school", school).param("curriculum", curriculum).param("offset", page * 50L)
                .query((rs, i) -> new PaperSummary(rs.getLong("id"), rs.getString("title"), rs.getString("status"),
                        rs.getString("created"), rs.getObject("previous_id", Long.class))).list();
    }

    Edition paper(long school, long id, boolean lock) {
        return jdbc.sql("""
                select id, status, author_id, previous_id, snapshot from paper_editions where school_id = :school and id = :id
                """ + (lock ? " for update" : "")).param("school", school).param("id", id)
                .query((rs, i) -> new Edition(rs.getLong("id"), rs.getString("status"), rs.getLong("author_id"),
                        rs.getObject("previous_id", Long.class), decode(rs.getString("snapshot"), Snapshot.class)))
                .optional().orElseThrow(() -> new ResourceNotFoundException("Paper not found."));
    }

    long insertPaper(long school, long actor, Long previous, Snapshot snapshot) {
        Blueprint blueprint = snapshot.blueprint();
        if (blueprint.scope() == null) {
            return jdbc.sql("""
                    insert into paper_editions (school_id, curriculum, author_id, previous_id, title, snapshot)
                    values (:school, :curriculum, :actor, :previous, :title, cast(:snapshot as jsonb))
                    returning id
                    """).param("school", school).param("curriculum", blueprint.curriculum()).param("actor", actor)
                    .param("previous", previous).param("title", blueprint.title()).param("snapshot", encode(snapshot))
                    .query(Long.class).single();
        }
        return scoped(jdbc.sql("""
                insert into paper_editions (school_id, class_id, subject_id, academic_year_id, exam_setup_id,
                      author_id, previous_id, title, snapshot, curriculum)
                values (:school, :class, :subject, :year, :exam, :actor, :previous, :title, cast(:snapshot as jsonb), :curriculum)
                returning id
                """), school, blueprint.scope()).param("exam", blueprint.examId()).param("actor", actor).param("previous", previous)
                .param("title", blueprint.title()).param("snapshot", encode(snapshot))
                .param("curriculum", blueprint.curriculum()).query(Long.class).single();
    }

    void supersedeDraft(long school, long id) {
        jdbc.sql("update paper_editions set status = 'SUPERSEDED' where school_id = :school and id = :id and status = 'DRAFT'")
                .param("school", school).param("id", id).update();
    }

    void deletePaper(long school, long id) {
        jdbc.sql("delete from paper_editions where school_id = :school and id = :id")
                .param("school", school).param("id", id).update();
    }

    boolean questionsStillApproved(List<Long> ids) {
        return jdbc.sql("""
                select id from paper_bank_questions where id in (:ids) and status = 'APPROVED' order by id for share
                """).param("ids", ids).query(Long.class).list().size() == ids.size();
    }

    void approvePaper(long school, Edition paper, long actor) {
        jdbc.sql("""
                update paper_editions set status = 'APPROVED', reviewed_by = :actor, reviewed_at = now()
                where school_id = :school and id = :id
                """).param("school", school).param("actor", actor).param("id", paper.id()).update();
        jdbc.sql("""
                insert into paper_question_usage (paper_id, question_id, set_number, question_number)
                select p.id, (q.value->>'id')::bigint, s.ordinality, item.ordinality
                from paper_editions p
                cross join lateral jsonb_array_elements(p.snapshot->'sets') with ordinality s
                cross join lateral jsonb_array_elements(s.value) with ordinality item
                cross join lateral jsonb_array_elements(item.value->'questions') q
                where p.id = :id and p.school_id = :school
                """).param("id", paper.id()).param("school", school).update();
    }

    List<History> history(long school, Scope scope, long id) {
        return scoped(jdbc.sql("""
                select p.id, p.title, h.set_number, h.question_number, p.reviewed_at::text as approved
                from (select * from paper_editions where
                """ + PAPER_SCOPE + """
                ) p join paper_question_usage h on h.paper_id = p.id where h.question_id = :id
                order by p.id desc, h.set_number, h.question_number limit 100
                """), school, scope).param("id", id).query((rs, i) -> new History(rs.getLong("id"),
                rs.getString("title"), rs.getInt("set_number"), rs.getInt("question_number"), rs.getString("approved"))).list();
    }

    boolean hasPendingDraft(long school, long objective, Fallback request) {
        return jdbc.sql("""
                select exists (select 1 from paper_bank_questions q
                    join paper_syllabus_objectives o on o.id = q.objective_id
                    where o.school_id = :school and q.objective_id = :objective and q.bank = 'SCHOOL'
                      and q.status = 'DRAFT' and q.content->>'type' = :type and q.content->>'difficulty' = :difficulty
                      and q.content->>'kind' = :kind and q.content->>'marks' = :marks)
                """).param("school", school).param("objective", objective).param("type", request.type().name())
                .param("difficulty", request.difficulty().name()).param("kind", request.kind().name())
                .param("marks", Integer.toString(request.marks())).query(Boolean.class).single();
    }

    boolean claimAiCall(long school, int limit) {
        return jdbc.sql("""
                insert into paper_ai_daily_requests (school_id, usage_day, calls) values (:school, (now() at time zone 'UTC')::date, 1)
                on conflict (school_id, usage_day) do update set calls = paper_ai_daily_requests.calls + 1, last_started_at = clock_timestamp()
                where paper_ai_daily_requests.calls < :limit
                  and paper_ai_daily_requests.last_started_at < clock_timestamp() - interval '30 seconds'
                """).param("school", school).param("limit", limit).update() == 1;
    }

    private static JdbcClient.StatementSpec scoped(JdbcClient.StatementSpec statement, long school, Scope scope) {
        return statement.param("school", school).param("class", scope.classId())
                .param("subject", scope.subjectId()).param("year", scope.yearId());
    }

    private static Scope scope(ResultSet rs) throws SQLException {
        return new Scope(rs.getLong("class_id"), rs.getLong("subject_id"), rs.getLong("academic_year_id"));
    }

    private static ScopeOption scopeOption(ResultSet rs) throws SQLException {
        return new ScopeOption(scope(rs), rs.getString("class_name"), rs.getString("subject_name"), rs.getString("year_name"));
    }

    private static Objective objective(ResultSet rs) throws SQLException {
        return new Objective(rs.getLong("local_objective"), new Anchor(rs.getString("board_code"), rs.getString("grade_code"),
                rs.getString("subject_code"), rs.getString("chapter_code"), rs.getString("chapter_title"),
                rs.getString("objective_code"), rs.getString("objective_text"), rs.getString("source_reference")));
    }

    private BankRow bankRow(ResultSet rs) throws SQLException {
        Long school = rs.getObject("school_id", Long.class);
        return new BankRow(question(rs), school, school == null ? null : scope(rs), rs.getObject("curriculum_pack_id", Long.class));
    }

    private Question question(ResultSet rs) throws SQLException {
        var objective = rs.getObject("local_objective", Long.class) == null ? null : objective(rs);
        return new Question(rs.getLong("question_id"), objective, Bank.valueOf(rs.getString("bank")),
                rs.getString("status"), rs.getString("origin"), rs.getLong("author_id"),
                decode(rs.getString("content"), Content.class), rs.getInt("uses"), false, false, rs.getString("standalone_curriculum"));
    }

    private String encode(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize question paper data", e);
        }
    }

    private <T> T decode(String value, Class<T> type) {
        try {
            return json.readValue(value, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot read question paper data", e);
        }
    }
}
