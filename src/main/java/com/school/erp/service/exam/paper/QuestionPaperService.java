package com.school.erp.service.exam.paper;

import com.google.ortools.sat.CpSolverStatus;
import com.school.erp.dto.exam.paper.PaperModels.*;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.exception.BadRequestException;
import com.school.erp.exception.ConflictException;
import com.school.erp.exception.ForbiddenException;
import com.school.erp.security.AuthContextHolder;
import com.school.erp.security.AuthenticatedUser;
import com.school.erp.service.auth.AuthorizationService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class QuestionPaperService {
    public static final String VIEW = "question_paper.papers.view";
    public static final String EDIT = "question_paper.papers.edit";
    public static final String REVIEW = "question_paper.papers.review";
    public static final String SYLLABUS = "question_paper.papers.syllabus";

    private static final Pattern CODE = Pattern.compile("[a-z0-9][a-z0-9_-]{0,49}");
    private final PaperStore store;
    private final PaperOptimizer optimizer;
    private final AuthorizationService permissions;
    private final PaperAiFallback ai;
    private final Validator validator;

    public Catalog catalog() {
        var user = actor();
        return new Catalog(central(user), !central(user) && ai.available(), true, true,
                CentralPilot.CBSE_PHYSICS, central(user) ? List.of() : scopes(user));
    }

    public List<Objective> centralObjectives(String curriculum) {
        var user = actor();
        if (!central(user)) school(user);
        String normalized = curriculum == null || curriculum.isBlank() ? null : curriculum.strip();
        return store.centralObjectives(normalized);
    }

    public BankCapacity centralCapacity(String curriculum) {
        var user = actor();
        if (!central(user)) school(user);
        return store.centralCapacity(requireCentralSubject(curriculum).syllabusKey());
    }

    public List<Question> centralQuestions(String curriculum, String chapter, Long objectiveId, int page) {
        var user = actor();
        long schoolId = school(user);
        String normalizedCurriculum = curriculum == null || curriculum.isBlank() ? null : curriculum.strip();
        String normalizedChapter = chapter == null || chapter.isBlank() ? null : chapter.strip();
        return store.centralApprovedQuestions(schoolId, normalizedCurriculum, normalizedChapter, objectiveId, page).stream()
                .map(PaperStore.BankRow::question).toList();
    }

    public List<PaperSummary> centralPapers(String curriculum, int page) {
        var user = actor();
        long schoolId = school(user);
        return store.centralPapers(schoolId, requireCentralSubject(curriculum).syllabusKey(), page);
    }

    public List<ExamOption> exams(Scope scope) {
        var user = actor();
        requireScope(user, scope);
        return store.exams(school(user), scope);
    }

    public List<Objective> objectives(Scope scope) {
        var user = actor();
        if (!central(user)) requireScope(user, scope);
        return store.objectives(user.schoolId(), scope);
    }

    public Objective createObjective(ObjectiveInput input) {
        var user = actor();
        Scope scope = central(user) ? null : requireScope(user, input.scope()).scope();
        var anchor = normalizeAnchor(input.anchor());
        var existing = store.objectives(user.schoolId(), scope);
        if (existing.stream().map(Objective::anchor).anyMatch(o -> curriculum(o).equals(curriculum(anchor))
                && o.chapter().equals(anchor.chapter()) && !o.chapterTitle().equals(anchor.chapterTitle()))) {
            throw new BadRequestException("Use the existing chapter title for this chapter code.");
        }
        try {
            return new Objective(store.insertObjective(user.schoolId(), scope, anchor, user.userId()), anchor);
        } catch (DuplicateKeyException e) {
            throw new ConflictException("This syllabus objective code already exists in the selected curriculum.");
        }
    }

    public List<Question> questions(Scope scope, int page, Bank bank, String status) {
        var user = actor();
        if (!central(user)) requireScope(user, scope);
        return store.visibleQuestions(user.schoolId(), scope, user.userId(), admin(user), page, bank, status).stream()
                .map(row -> central(user) || Objects.equals(scope, row.scope()) ? decorate(user, row) : row.question())
                .toList();
    }

    public Question createQuestion(QuestionInput input) {
        var user = actor();
        checkQuestionInput(user, input, null);
        var normalized = new QuestionInput(input.objectiveId(), input.bank(), validateContent(input.content()), input.bankKey());
        return decorate(user, store.bankRow(user.schoolId(), store.insertQuestion(normalized, user.userId(), "MANUAL"), false));
    }

    @Transactional
    public Question updateQuestion(long id, QuestionInput input) {
        var user = actor();
        var row = writableQuestion(user, id);
        if (!canEditQuestion(user, row)) throw new ForbiddenException("Only a draft's author or an administrator can edit it.");
        checkQuestionInput(user, input, row.scope());
        if (row.packId() != null && !Objects.equals(row.question().objective().id(), input.objectiveId())) {
            throw new BadRequestException("Keep the syllabus objective on an imported curriculum question.");
        }
        boolean linkingStandalone = row.question().objective() == null && input.objectiveId() != null;
        if (linkingStandalone) {
            var objective = store.objectiveForWrite(null, input.objectiveId());
            var subject = PaperBatchImport.requirePilotSubject(row.question().bankKey(), false);
            if (!subject.syllabusKey().equals(curriculum(objective.anchor()))) {
                throw new BadRequestException("Choose a CBSE Class 11 Physics syllabus objective for this question.");
            }
        }
        store.updateQuestion(id, new QuestionInput(input.objectiveId(), input.bank(), validateContent(input.content()), input.bankKey()));
        if (linkingStandalone) store.attachLinkedQuestionToPack(id);
        return decorate(user, store.bankRow(user.schoolId(), id, false));
    }

    public List<Long> reviewableQuestions(Scope scope, Bank bank) {
        var user = actor();
        if (!central(user)) requireScope(user, scope);
        return store.visibleDrafts(user.schoolId(), scope, user.userId(), admin(user), bank).stream()
                .filter(row -> canReviewQuestion(user, row))
                .map(row -> row.question().id()).toList();
    }

    @Transactional
    public int approveQuestions(QuestionApproval input) {
        var user = actor();
        if (!central(user)) requireScope(user, input.scope());
        var ids = input.ids().stream().distinct().sorted().toList();
        for (int start = 0; start < ids.size(); start += 500) {
            var batch = ids.subList(start, Math.min(start + 500, ids.size()));
            var rows = store.lockQuestions(user.schoolId(), input.scope(), user.userId(), admin(user), batch);
            if (rows.size() != batch.size()) throw new ForbiddenException("Some questions are outside this bank or academic scope.");
            for (var row : rows) {
                if (!central(user) && !Objects.equals(input.scope(), row.scope())) {
                    throw new ForbiddenException("Some questions are outside this academic scope.");
                }
                if (!mayReviewQuestion(user, row)) throw new ForbiddenException("You cannot approve every selected question.");
                if (!"APPROVED".equals(row.question().status())) validateApproval(row.question());
            }
            var drafts = rows.stream().filter(row -> "DRAFT".equals(row.question().status()))
                    .map(row -> row.question().id()).toList();
            if (!drafts.isEmpty()) store.reviewQuestions(drafts, user.userId(), "APPROVED");
        }
        return ids.size();
    }

    private void validateApproval(Question question) {
        if (!"DRAFT".equals(question.status())) throw new ConflictException("Only drafts can be approved.");
        validateContent(question.content());
    }

    @Transactional
    public Question reviewQuestion(long id, boolean approve) {
        var user = actor();
        var row = writableQuestion(user, id);
        if (approve && "APPROVED".equals(row.question().status()) && mayReviewQuestion(user, row)) return decorate(user, row);
        if (!canReviewQuestion(user, row)) throw new ForbiddenException("A reviewer must have access to this bank and question.");
        if (approve) validateApproval(row.question());
        store.reviewQuestion(id, user.userId(), approve ? "APPROVED" : "RETIRED");
        return decorate(user, store.bankRow(user.schoolId(), id, false));
    }

    public List<History> history(Scope scope, long id) {
        var user = actor();
        requireScope(user, scope);
        store.visibleQuestion(school(user), scope, user.userId(), admin(user), id);
        return store.history(school(user), scope, id);
    }

    public List<PaperSummary> papers(Scope scope, int page) {
        var user = actor();
        requireScope(user, scope);
        return store.papers(school(user), scope, page);
    }

    public Paper paper(long id) {
        var user = actor();
        var row = store.paper(school(user), id, false);
        var scope = row.snapshot().blueprint().scope();
        if (scope != null) requireScope(user, scope);
        return decorate(user, row);
    }

    @Transactional
    public Result generate(Blueprint blueprint) {
        var user = actor();
        ScopeOption scope = verifyBlueprint(user, blueprint);
        return generate(user, blueprint, scope, null, Set.of(), Set.of());
    }

    @Transactional
    public Result regenerate(long id, int seed) {
        var user = actor();
        var previous = editablePaper(user, id);
        var original = previous.snapshot().blueprint();
        var updated = new Blueprint(original.scope(), original.curriculum(), original.examId(), original.title(),
                original.instructions(), original.total(), original.minutes(), original.sets(), seed, original.avoidDays(),
                original.chapters(), original.difficulty(), original.rules(), original.minimumKinds());
        var scope = verifyBlueprint(user, updated);
        var exclusions = new HashSet<String>();
        printed(previous.snapshot()).forEach(q -> exclusions.add(PaperOptimizer.template(q)));
        return generate(user, updated, scope, id, exclusions, Set.of());
    }

    @Transactional
    public Paper replace(long id, int set, int number) {
        var user = actor();
        var previous = editablePaper(user, id);
        Snapshot snapshot = previous.snapshot();
        var blueprint = snapshot.blueprint();
        verifyBlueprint(user, blueprint);
        if (set < 1 || set > snapshot.sets().size() || number < 1 || number > snapshot.sets().get(set - 1).size()) {
            throw new BadRequestException("Select a question from a valid set.");
        }
        var sets = new ArrayList<>(snapshot.sets());
        var slots = new ArrayList<>(sets.get(set - 1));
        var replacement = optimizer.replacement(blueprint, candidates(user, blueprint), slots.get(number - 1), printed(snapshot));
        slots.set(number - 1, replacement);
        sets.set(set - 1, balanceChoices(slots, blueprint.seed() + set));
        var saved = save(user, id, new Snapshot(blueprint, sets, snapshot.schoolName(), snapshot.className(),
                snapshot.subjectName(), snapshot.yearName()));
        return decorate(user, saved);
    }

    @Transactional
    public Paper approve(long id) {
        var user = actor();
        var row = store.paper(school(user), id, true);
        var context = row.snapshot().blueprint();
        verifyBlueprint(user, context);
        if ("APPROVED".equals(row.status())) return decorate(user, row);
        if (!"DRAFT".equals(row.status())) throw new ConflictException("Open the latest draft to approve this paper.");
        if (!store.questionsStillApproved(printed(row.snapshot()).stream().map(Question::id).distinct().toList())) {
            throw new ConflictException("A question is no longer approved. Replace it or regenerate the draft before approval.");
        }
        store.approvePaper(school(user), row, user.userId());
        return decorate(user, store.paper(school(user), id, false));
    }

    @Transactional
    public void deletePaper(long id) {
        var user = actor();
        var row = store.paper(school(user), id, true);
        var scope = row.snapshot().blueprint().scope();
        if (scope != null) requireScope(user, scope);
        if (!admin(user) && row.authorId() != user.userId()) {
            throw new ForbiddenException("Only the author or an administrator can delete this paper.");
        }
        store.deletePaper(school(user), id);
    }

    public Question fallback(Fallback request) {
        var user = actor();
        Blueprint blueprint = request.blueprint();
        verifyBlueprint(user, blueprint);
        if (!ai.available()) throw new BadRequestException("AI fallback is disabled.");
        var objective = store.objectiveForWrite(school(user), request.objectiveId());
        if (!store.objectiveScope(school(user), objective.id()).equals(blueprint.scope())
                || !blueprint.curriculum().equals(curriculum(objective.anchor()))
                || !blueprint.chapters().containsKey(objective.anchor().chapter())
                || !blueprint.difficulty().containsKey(request.difficulty())
                || blueprint.rules().stream().noneMatch(r -> r.type() == request.type() && r.marks() == request.marks())) {
            throw new BadRequestException("Select an objective, difficulty and question rule from the active blueprint.");
        }
        if (!optimizer.structurallyFeasible(blueprint)) {
            throw new BadRequestException("Adjust the blueprint. Its distributions and time limit must be feasible before requesting an AI draft.");
        }
        var candidates = candidates(user, blueprint);
        if (optimizer.solve(blueprint, candidates).status() != CpSolverStatus.INFEASIBLE) {
            throw new ConflictException("AI fallback requires a proven shortage in the approved question bank.");
        }
        if (store.hasPendingDraft(school(user), objective.id(), request)) {
            throw new ConflictException("A matching draft already exists. Review it before requesting another AI draft.");
        }
        var templateKeys = candidates.stream().map(PaperOptimizer::template).distinct().limit(50).toList();
        var draft = validateContent(ai.draft(school(user), objective.anchor(), request, templateKeys));
        if (templateKeys.contains(draft.template())) {
            throw new BadRequestException("The draft reused an approved template. No question was saved.");
        }
        long id = store.insertQuestion(new QuestionInput(objective.id(), Bank.SCHOOL, draft), user.userId(), "AI");
        return decorate(user, store.bankRow(user.schoolId(), id, false));
    }

    Result generateQuick(Blueprint blueprint, Long previousPaperId) {
        var user = actor();
        ScopeOption scope = verifyBlueprint(user, blueprint);
        Set<Long> prior = Set.of();
        if (previousPaperId != null) {
            var previous = store.paper(school(user), previousPaperId, false).snapshot();
            var priorBlueprint = previous.blueprint();
            if (!priorBlueprint.scope().equals(blueprint.scope()) || !priorBlueprint.curriculum().equals(blueprint.curriculum())) {
                throw new BadRequestException("Select a previous paper from this curriculum and academic scope.");
            }
            prior = printed(previous).stream().map(Question::id).collect(java.util.stream.Collectors.toSet());
        }
        return generate(user, blueprint, scope, null, Set.of(), prior);
    }

    private Result generate(AuthenticatedUser user, Blueprint blueprint, ScopeOption scope, Long previous,
                            Set<String> exclusions, Set<Long> priorIds) {
        var input = candidates(user, blueprint).stream().filter(q -> !exclusions.contains(PaperOptimizer.template(q))).toList();
        var result = optimizer.solve(blueprint, input, priorIds);
        if (result.sets().isEmpty()) {
            String message = switch (result.status()) {
                case INFEASIBLE -> !priorIds.isEmpty() ? "No different set fits this preset with the currently approved questions."
                        : previous == null
                                ? (!optimizer.structurallyFeasible(blueprint)
                                    ? "The selected question mark sizes cannot add up to every chapter and difficulty target (for example, odd targets like 5 marks cannot be formed from only 2-mark or 4-mark rules). Add 1-mark or odd-mark rules, or adjust chapter/difficulty marks."
                                    : diagnoseInfeasible(blueprint, input))
                        : "There are too few unused templates for a fully different edition. Replace an individual slot or add questions.";
                case UNKNOWN -> "The solver reached its time limit. Try a narrower blueprint.";
                default -> "The optimization model could not produce a paper.";
            };
            return new Result(result.status().name(), null, message);
        }
        var sets = new ArrayList<List<Slot>>();
        for (int i = 0; i < result.sets().size(); i++) sets.add(balanceChoices(result.sets().get(i), blueprint.seed() + i + 1));
        var snapshot = new Snapshot(blueprint, sets, store.schoolName(school(user)), scope.className(),
                scope.subjectName(), scope.yearName());
        return new Result(result.status().name(), decorate(user, save(user, previous, snapshot)), "Draft ready for review.");
    }

    static String diagnoseInfeasible(Blueprint blueprint, List<Question> candidates) {
        var issues = new ArrayList<String>();
        int sets = Math.max(1, blueprint.sets());

        // 1. Chapter marks availability
        for (var entry : blueprint.chapters().entrySet()) {
            String chapter = entry.getKey();
            int needMarks = entry.getValue() * sets;
            var chapterQs = candidates.stream()
                    .filter(q -> q.objective() != null && chapter.equals(q.objective().anchor().chapter()))
                    .toList();
            if (chapterQs.isEmpty()) {
                issues.add("Chapter \"" + chapter + "\": 0 approved questions available (requested " + entry.getValue() + " marks).");
            } else {
                int availMarks = chapterQs.stream().mapToInt(q -> q.content().marks()).sum();
                if (availMarks < needMarks) {
                    issues.add("Chapter \"" + chapter + "\": need " + needMarks + " marks, only " + availMarks + " marks available across " + chapterQs.size() + " questions.");
                }
            }
        }

        // 2. Question type + marks + internal choices + duration estimate
        int minMinutes = 0;
        boolean rulesComplete = true;
        for (Rule rule : blueprint.rules()) {
            var matching = candidates.stream()
                    .filter(q -> q.content().type() == rule.type() && q.content().marks() == rule.marks())
                    .toList();
            int needed = (rule.count() + rule.choices()) * sets;
            if (matching.size() < needed) {
                issues.add(humanType(rule.type()) + " (" + rule.marks() + "m): need " + needed
                        + (rule.choices() > 0 ? " (includes " + (rule.choices() * sets) + " internal choice alternatives)" : "")
                        + ", found " + matching.size() + ".");
            }
            if (matching.size() >= rule.count()) {
                minMinutes += matching.stream().mapToInt(q -> q.content().minutes()).sorted().limit(rule.count()).sum();
            } else {
                rulesComplete = false;
            }
        }
        if (rulesComplete && minMinutes > blueprint.minutes()) {
            issues.add("Duration too short: minimum possible time for selected rules is " + minMinutes + " min (limit is " + blueprint.minutes() + " min).");
        }

        // 3. Difficulty marks availability (restricted to selected rule type+marks)
        var ruleMatching = candidates.stream()
                .filter(q -> blueprint.rules().stream().anyMatch(r -> r.type() == q.content().type() && r.marks() == q.content().marks()))
                .toList();
        for (var entry : blueprint.difficulty().entrySet()) {
            int needMarks = entry.getValue() * sets;
            int availMarks = ruleMatching.stream()
                    .filter(q -> q.content().difficulty() == entry.getKey())
                    .mapToInt(q -> q.content().marks()).sum();
            if (availMarks < needMarks) {
                issues.add(humanEnum(entry.getKey().name()) + " difficulty: need " + needMarks + " marks from selected question types, found " + availMarks + " marks.");
            }
        }

        // 4. Minimum questions by task (restricted to selected rule type+marks)
        for (var entry : blueprint.minimumKinds().entrySet()) {
            int needCount = entry.getValue() * sets;
            long availCount = ruleMatching.stream()
                    .filter(q -> q.content().kind() == entry.getKey())
                    .count();
            if (availCount < needCount) {
                issues.add(humanEnum(entry.getKey().name()) + " task: need " + needCount + " from selected question types, found " + availCount + ".");
            }
        }

        if (issues.isEmpty()) {
            return "No combination of approved questions satisfies all constraints simultaneously (check internal choice pairs requiring matching type, marks, difficulty, task, and duration on different objectives, or relax task/difficulty limits).";
        }
        return "Cannot generate paper with the current blueprint:\n" + issues.stream().map(i -> "• " + i).collect(java.util.stream.Collectors.joining("\n"));
    }

    private static String humanType(Type type) {
        return switch (type) {
            case MCQ -> "MCQ";
            case SHORT_ANSWER -> "Short answer";
            case LONG_ANSWER -> "Long answer";
            case TRUE_FALSE -> "True / false";
            case FILL_IN -> "Fill in the blank";
            case CASE_STUDY -> "Case study";
        };
    }

    private static String humanEnum(String value) {
        String lower = value.toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    private ScopeOption verifyBlueprint(AuthenticatedUser user, Blueprint blueprint) {
        if (blueprint.scope() == null) {
            school(user);
            var subject = requireCentralSubject(blueprint.curriculum());
            optimizer.validate(blueprint);
            if (blueprint.examId() != null) {
                throw new BadRequestException("Examinations cannot be linked to a standalone central paper.");
            }
            var chapters = store.centralObjectives(subject.syllabusKey()).stream().map(Objective::anchor)
                    .map(Anchor::chapter).collect(java.util.stream.Collectors.toSet());
            if (!chapters.containsAll(blueprint.chapters().keySet())) {
                throw new BadRequestException("Every chapter in the blueprint must belong to the selected syllabus.");
            }
            var pilot = CentralPilot.CBSE_PHYSICS;
            return new ScopeOption(null, pilot.gradeLabel(), subject.subjectLabel(), pilot.boardLabel());
        }
        var scope = requireScope(user, blueprint.scope());
        optimizer.validate(blueprint);
        if (blueprint.examId() != null && store.exams(school(user), scope.scope()).stream()
                .noneMatch(e -> e.id() == blueprint.examId())) {
            throw new BadRequestException("That examination is unavailable for this class, subject and academic year.");
        }
        var chapters = store.objectives(school(user), scope.scope()).stream().map(Objective::anchor)
                .filter(a -> curriculum(a).equals(blueprint.curriculum())).map(Anchor::chapter).collect(java.util.stream.Collectors.toSet());
        if (!chapters.containsAll(blueprint.chapters().keySet())) {
            throw new BadRequestException("Every chapter in the blueprint must belong to the selected syllabus.");
        }
        return scope;
    }

    private static PilotSubject requireCentralSubject(String curriculum) {
        if (curriculum == null || curriculum.isBlank()) {
            throw new BadRequestException("Select a board, grade and subject.");
        }
        String key = curriculum.strip();
        return CentralPilot.CBSE_PHYSICS.subjects().stream()
                .filter(item -> item.syllabusKey().equals(key))
                .findFirst()
                .orElseThrow(() -> new BadRequestException("Selected subject is not available in the central syllabus."));
    }

    private PaperStore.Edition save(AuthenticatedUser user, Long previous, Snapshot snapshot) {
        long id = store.insertPaper(school(user), user.userId(), previous, snapshot);
        if (previous != null) store.supersedeDraft(school(user), previous);
        return store.paper(school(user), id, false);
    }

    private List<Question> candidates(AuthenticatedUser user, Blueprint blueprint) {
        var bank = blueprint.scope() == null
                ? store.centralCandidates(school(user), blueprint)
                : store.candidates(school(user), user.userId(), blueprint);
        if (bank.size() > 1200) throw new BadRequestException("More than 1,200 approved candidates match. Narrow the chapter selection.");
        return bank;
    }

    private static List<Question> printed(Snapshot snapshot) {
        return snapshot.sets().stream().flatMap(Collection::stream).flatMap(slot -> slot.questions().stream()).toList();
    }

    static List<Slot> balanceChoices(List<Slot> slots, int seed) {
        var random = new Random(seed);
        var cycle = new ArrayList<>(List.of(0, 1, 2, 3));
        var output = new ArrayList<Slot>();
        int mcqIndex = 0;
        for (Slot slot : slots) {
            var question = slot.first();
            var c = question.content();
            if (c.type() != Type.MCQ) {
                output.add(slot);
                continue;
            }
            if (mcqIndex % 4 == 0) Collections.shuffle(cycle, random);
            var incorrect = new ArrayList<>(c.options().stream().filter(o -> !o.correct()).toList());
            Collections.shuffle(incorrect, random);
            incorrect.add(cycle.get(mcqIndex++ % 4), c.options().stream().filter(Option::correct).findFirst().orElseThrow());
            var shuffled = new Content(c.type(), c.kind(), c.difficulty(), c.marks(), c.minutes(), c.template(),
                    c.sourceItem(), c.prompt(), c.answer(), c.rubric(), incorrect, c.graph());
            output.add(new Slot(List.of(new Question(question.id(), question.objective(), question.bank(), question.status(),
                    question.origin(), question.authorId(), shuffled, question.uses(), false, false))));
        }
        return output;
    }

    Content validateContent(Content c) {
        var errors = validator.validate(c);
        if (!errors.isEmpty()) {
            ConstraintViolation<Content> error = errors.iterator().next();
            throw new BadRequestException("Question " + error.getPropertyPath() + " " + error.getMessage() + ".");
        }
        if (c.rubric().stream().mapToInt(Rubric::marks).sum() != c.marks()) {
            throw new BadRequestException("Marking scheme steps must add up to the question marks.");
        }
        var options = c.options() == null ? List.<Option>of() : c.options();
        if (c.type() == Type.MCQ) {
            if (options.size() != 4 || options.stream().filter(Option::correct).count() != 1
                    || options.stream().map(o -> normalize(o.text())).distinct().count() != 4
                    || options.stream().filter(o -> !o.correct()).anyMatch(o -> o.rationale() == null || o.rationale().isBlank())) {
                throw new BadRequestException("MCQs need four distinct options, exactly one correct option and a rationale for each distractor.");
            }
        } else if (!options.isEmpty()) {
            throw new BadRequestException("Option lists are supported only for MCQs.");
        }
        if (c.graph() != null && (c.graph().points().stream().anyMatch(p -> !Double.isFinite(p.x()) || !Double.isFinite(p.y())
                        || Math.abs(p.x()) > 1e12 || Math.abs(p.y()) > 1e12)
                || c.graph().points().stream().map(Point::x).distinct().count() < 2)) {
            throw new BadRequestException("A graph needs finite coordinates and at least two distinct x values.");
        }
        return new Content(c.type(), c.kind(), c.difficulty(), c.marks(), c.minutes(), normalize(c.template()),
                c.sourceItem() == null ? "" : normalize(c.sourceItem()), c.prompt().strip(), c.answer().strip(),
                c.rubric(), options, c.graph());
    }

    private void checkQuestionInput(AuthenticatedUser user, QuestionInput input, Scope current) {
        if (central(user)) {
            if (input.bank() != Bank.CENTRAL) throw new BadRequestException("Choose the central bank.");
            if (input.objectiveId() == null) PaperBatchImport.requirePilotSubject(input.bankKey(), false);
            else store.objectiveForWrite(null, input.objectiveId());
            return;
        }
        if (input.bankKey() != null) throw new BadRequestException("Central subject keys are only available in the central bank.");
        if (input.bank() == Bank.CENTRAL) throw new ForbiddenException("Central questions require platform administration.");
        if (input.objectiveId() == null) throw new BadRequestException("Choose a topic for this school or teacher question.");
        Scope selected = store.objectiveScope(school(user), input.objectiveId());
        requireScope(user, selected);
        if (current != null && !current.equals(selected)) throw new BadRequestException("Move between academic scopes by creating a new draft.");
    }

    private PaperStore.BankRow writableQuestion(AuthenticatedUser user, long id) {
        var row = store.bankRow(user.schoolId(), id, true);
        if (!central(user)) requireScope(user, row.scope());
        return row;
    }

    private PaperStore.Edition editablePaper(AuthenticatedUser user, long id) {
        var row = store.paper(school(user), id, true);
        var scope = row.snapshot().blueprint().scope();
        if (scope != null) requireScope(user, scope);
        if ("SUPERSEDED".equals(row.status())) throw new ConflictException("Open the latest revision to make changes.");
        if (!admin(user) && row.authorId() != user.userId()) throw new ForbiddenException("Only the author or an administrator can revise this paper.");
        return row;
    }

    private Paper decorate(AuthenticatedUser user, PaperStore.Edition p) {
        return new Paper(p.id(), p.status(), p.authorId(), p.previousId(),
                !"SUPERSEDED".equals(p.status()) && (admin(user) || p.authorId() == user.userId()) && allowed(user, EDIT),
                "DRAFT".equals(p.status()) && allowed(user, REVIEW), p.snapshot());
    }

    private Question decorate(AuthenticatedUser user, PaperStore.BankRow row) {
        var q = row.question();
        return new Question(q.id(), q.objective(), q.bank(), q.status(), q.origin(), q.authorId(), q.content(), q.uses(),
                canEditQuestion(user, row) && allowed(user, EDIT), canReviewQuestion(user, row) && allowed(user, REVIEW), q.bankKey());
    }

    private static boolean canEditQuestion(AuthenticatedUser user, PaperStore.BankRow row) {
        return Objects.equals(row.schoolId(), user.schoolId()) && "DRAFT".equals(row.question().status())
                && (admin(user) || row.question().authorId() == user.userId());
    }

    private static boolean canReviewQuestion(AuthenticatedUser user, PaperStore.BankRow row) {
        return mayReviewQuestion(user, row) && !"RETIRED".equals(row.question().status());
    }

    private static boolean mayReviewQuestion(AuthenticatedUser user, PaperStore.BankRow row) {
        var q = row.question();
        return Objects.equals(row.schoolId(), user.schoolId())
                && (admin(user) || (q.authorId() != user.userId() && q.bank() == Bank.SCHOOL))
                && (!"AI".equals(q.origin()) || q.authorId() != user.userId());
    }

    private boolean allowed(AuthenticatedUser user, String permission) {
        return user.role() == UserRole.SUPER_ADMIN || permissions.hasPermission(school(user), user.userId(), permission);
    }

    private List<ScopeOption> scopes(AuthenticatedUser user) {
        return store.scopes(school(user), user.userId(), admin(user));
    }

    ScopeOption requireScope(AuthenticatedUser user, Scope scope) {
        school(user);
        return scopes(user).stream().filter(option -> option.scope().equals(scope)).findFirst()
                .orElseThrow(() -> new ForbiddenException("This class, subject and academic year are outside your assigned scope."));
    }

    static AuthenticatedUser actor() {
        var user = AuthContextHolder.get();
        if (user == null || user.userId() == null || user.role() == UserRole.STUDENT || user.role() == UserRole.PARENT) {
            throw new ForbiddenException("Staff authentication is required.");
        }
        return user;
    }

    static long school(AuthenticatedUser user) {
        if (user.schoolId() == null) throw new ForbiddenException("Select a school context to work on examination papers.");
        return user.schoolId();
    }

    static boolean central(AuthenticatedUser user) {
        return user.role() == UserRole.SUPER_ADMIN && user.schoolId() == null && user.impersonatorId() == null;
    }

    private static boolean admin(AuthenticatedUser user) {
        return user.role() == UserRole.ADMIN || user.role() == UserRole.SUPER_ADMIN;
    }

    static Anchor normalizeAnchor(Anchor a) {
        return new Anchor(code(a.board()), code(a.grade()), code(a.subject()), code(a.chapter()),
                a.chapterTitle().strip(), code(a.objective()), a.objectiveText().strip(), a.reference().strip());
    }

    static String curriculum(Anchor a) { return String.join("/", a.board(), a.grade(), a.subject()); }

    static String code(String value) {
        String code = normalize(value);
        if (!CODE.matcher(code).matches()) throw new BadRequestException("Syllabus codes use letters, numbers, hyphens and underscores.");
        return code;
    }

    private static String normalize(String value) {
        return value.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }
}
