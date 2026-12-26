package com.school.erp.dto.exam.paper;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.Map;

public final class PaperModels {
    private PaperModels() {}

    public enum Bank { CENTRAL, SCHOOL, TEACHER }
    public enum Difficulty { EASY, MEDIUM, HARD }
    public enum Type { MCQ, SHORT_ANSWER, LONG_ANSWER, TRUE_FALSE, FILL_IN, CASE_STUDY }
    public enum Kind { CONCEPTUAL, GRAPHICAL, DIAGRAM, NUMERICAL, DERIVATION, APPLICATION, REASONING }

    public record Scope(@NotNull @Positive Long classId, @NotNull @Positive Long subjectId, @NotNull @Positive Long yearId) {}
    public record ScopeOption(Scope scope, String className, String subjectName, String yearName) {}
    public record QuestionApproval(@Valid Scope scope, @NotEmpty List<@NotNull @Positive Long> ids) {}
    public record ExamOption(long id, String name) {}
    public record TypeMarkCount(Type type, int marks, int count) {}
    public record BankCapacity(int total, Map<String, Integer> chapters, Map<Difficulty, Integer> difficulty,
                               Map<Kind, Integer> kinds, List<TypeMarkCount> rules) {}
    public record Catalog(boolean central, boolean aiAvailable, boolean quickGenerateAvailable, boolean batchImportAvailable, CentralPilot centralPilot, List<ScopeOption> scopes) {}

    public record PilotSubject(String subject, String subjectLabel, String bankKey, String syllabusKey) {}

    public record CentralPilot(String board, String boardLabel, String grade, String gradeLabel,
                               List<PilotSubject> subjects) {
        public static final CentralPilot CBSE_PHYSICS = new CentralPilot("cbse", "CBSE", "11", "Class 11", List.of(
                new PilotSubject("physics-i", "Physics-I", "cbse/11/physics-i", "cbse/11/physics-i-042-en-2026-27"),
                new PilotSubject("physics-2", "Physics-2", "cbse/11/physics-2", "cbse/11/physics-2-042-en-2026-27")
        ));
    }

    public record Anchor(
            @NotBlank @Size(max = 50) String board,
            @NotBlank @Size(max = 50) String grade,
            @NotBlank @Size(max = 50) String subject,
            @NotBlank @Size(max = 50) String chapter,
            @NotBlank @Size(max = 150) String chapterTitle,
            @NotBlank @Size(max = 50) String objective,
            @NotBlank @Size(max = 2000) String objectiveText,
            @NotBlank @Size(max = 400) String reference) {}
    public record ObjectiveInput(@Valid Scope scope, @Valid @NotNull Anchor anchor) {}
    public record Objective(long id, Anchor anchor) {}

    public record Option(@NotBlank @Size(max = 400) String text,
                         @Size(max = 500) String rationale, boolean correct) {}
    public record Rubric(@NotBlank @Size(max = 1000) String criterion, @Min(1) @Max(100) int marks) {}
    public record Point(double x, double y) {}
    public record Graph(@NotBlank @Size(max = 60) String xLabel, @NotBlank @Size(max = 60) String yLabel,
                        @NotNull @Size(min = 2, max = 30) List<@NotNull Point> points) {}
    public record Content(@NotNull Type type, @NotNull Kind kind, @NotNull Difficulty difficulty,
                          @Min(1) @Max(100) int marks, @Min(1) @Max(180) int minutes,
                          @NotBlank @Size(max = 80) String template,
                          @Size(max = 120) String sourceItem,
                          @NotBlank @Size(max = 5000) String prompt,
                          @NotBlank @Size(max = 3000) String answer,
                          @NotNull @Size(min = 1, max = 20) List<@Valid @NotNull Rubric> rubric,
                          @Size(max = 4) List<@Valid @NotNull Option> options,
                          @Valid Graph graph) {}
    public record QuestionInput(@Positive Long objectiveId, @NotNull Bank bank, @Valid @NotNull Content content,
                                @Size(max = 152) String bankKey) {
        public QuestionInput(Long objectiveId, Bank bank, Content content) {
            this(objectiveId, bank, content, null);
        }
    }
    public record Question(long id, Objective objective, Bank bank, String status, String origin,
                           long authorId, Content content, int uses, boolean editable, boolean reviewable, String bankKey) {
        public Question(long id, Objective objective, Bank bank, String status, String origin,
                        long authorId, Content content, int uses, boolean editable, boolean reviewable) {
            this(id, objective, bank, status, origin, authorId, content, uses, editable, reviewable, null);
        }
    }

    public record Rule(@NotNull Type type, @Min(1) @Max(100) int marks,
                       @Min(1) @Max(100) int count, @Min(0) @Max(100) int choices) {}
    public record Blueprint(@Valid Scope scope, @NotBlank @Size(max = 152) String curriculum, Long examId,
                            @NotBlank @Size(max = 150) String title, @Size(max = 1500) String instructions,
                            @Min(1) @Max(500) int total, @Min(1) @Max(480) int minutes,
                            @Min(1) @Max(4) int sets, int seed, @Min(0) @Max(365) int avoidDays,
                            @NotNull @Size(min = 1, max = 50) Map<@NotBlank String, @NotNull @Positive Integer> chapters,
                            @NotNull @Size(min = 1, max = 3) Map<Difficulty, @NotNull @Positive Integer> difficulty,
                            @NotNull @Size(min = 1, max = 20) List<@Valid @NotNull Rule> rules,
                            @NotNull @Size(max = 7) Map<Kind, @NotNull @Positive Integer> minimumKinds) {}
    public record Slot(List<Question> questions) {
        public Question first() { return questions.get(0); }
    }
    public record Snapshot(Blueprint blueprint, List<List<Slot>> sets, String schoolName,
                           String className, String subjectName, String yearName) {}
    public record PaperSummary(long id, String title, String status, String createdAt, Long previousId) {}
    public record Paper(long id, String status, long authorId, Long previousId,
                        boolean editable, boolean reviewable, Snapshot snapshot) {}
    public record Result(String status, Paper paper, String message) {}
    public record History(long paperId, String title, int setNumber, int questionNumber, String approvedAt) {}
    public record Preset(@NotBlank @Size(max = 50) String key, @NotBlank @Size(max = 150) String name,
                         @Size(max = 1500) String instructions, @Min(1) @Max(500) int total,
                         @Min(1) @Max(480) int minutes,
                         @NotNull @Size(min = 1, max = 50) Map<@NotBlank String, @NotNull @Positive Integer> chapters,
                         @NotNull @Size(min = 1, max = 3) Map<Difficulty, @NotNull @Positive Integer> difficulty,
                         @NotNull @Size(min = 1, max = 20) List<@Valid @NotNull Rule> rules,
                         @NotNull @Size(max = 7) Map<Kind, @NotNull @Positive Integer> minimumKinds) {
        public Blueprint blueprint(Scope scope, String curriculum, Long examId, int seed) {
            return new Blueprint(scope, curriculum, examId, name, instructions, total, minutes, 1, seed, 0,
                    chapters, difficulty, rules, minimumKinds);
        }
    }

    public record CurriculumConfig(
            @NotBlank @Size(max = 50) String board, @NotBlank @Size(max = 50) String grade,
            @NotBlank @Size(max = 50) String subject,
            @NotNull @Size(min = 1, max = 12) List<@NotBlank @Size(max = 100) String> subjectAliases,
            @NotNull @Size(min = 1, max = 12) List<@Valid @NotNull Preset> presets) {}
    public record ImportQuestion(@NotBlank @Size(max = 80) String key,
                                 @NotBlank @Size(max = 50) String chapter,
                                 @NotBlank @Size(max = 50) String objective,
                                 @Valid @NotNull Content content) {}
    public record CurriculumImport(@NotBlank @Size(max = 80) String key,
                                   @NotBlank @Size(max = 150) String name,
                                   @NotNull @Valid CurriculumConfig configuration,
                                   @NotNull @Size(min = 1, max = 1200) List<@Valid @NotNull Anchor> objectives,
                                   @NotNull @Size(min = 1, max = 1200) List<@Valid @NotNull ImportQuestion> questions) {}
    public record PackSummary(long id, String name, boolean published, int draft, int approved, int retired, List<Preset> presets) {}
    public record PresetCheck(String name, String status, int spareSlots, int totalSlots, boolean possibleAlternative) {}
    public record QuickSetup(Long activeId, List<PackSummary> packs) {}
    public record AdoptCurriculum(@NotNull @Valid Scope scope, @Positive long packId) {}
    public record QuickGenerate(@NotNull @Valid Scope scope, @NotBlank @Size(max = 50) String preset,
                                Long examId, int seed, @Positive Long previousPaperId) {}

    public record Fallback(@Valid @NotNull Blueprint blueprint, @Positive long objectiveId,
                           @NotNull Type type, @NotNull Difficulty difficulty, @NotNull Kind kind,
                           @Min(1) @Max(100) int marks) {}
}
