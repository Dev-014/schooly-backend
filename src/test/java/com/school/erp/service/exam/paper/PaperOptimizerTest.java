package com.school.erp.service.exam.paper;

import com.google.ortools.sat.CpSolverStatus;
import com.school.erp.dto.exam.paper.PaperModels.*;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class PaperOptimizerTest {
    private final PaperOptimizer optimizer = new PaperOptimizer();

    @Test
    void matchesSetStructureAndCountsOnlyAttemptedOptions() {
        var bank = IntStream.rangeClosed(1, 10).mapToObj(this::question).toList();
        var outcome = optimizer.solve(blueprint(9), bank);
        assertThat(outcome.status()).isIn(CpSolverStatus.OPTIMAL, CpSolverStatus.FEASIBLE);
        var printed = outcome.sets().stream().flatMap(List::stream).flatMap(slot -> slot.questions().stream()).toList();
        assertThat(printed).hasSize(6);
        assertThat(printed.stream().map(q -> q.content().template()).toList()).doesNotHaveDuplicates();
        for (var slots : outcome.sets()) {
            assertThat(slots.stream().mapToInt(s -> s.first().content().marks()).sum()).isEqualTo(5);
            assertThat(slots.stream().mapToInt(s -> s.first().content().minutes()).sum()).isEqualTo(9);
            var choice = slots.stream().filter(s -> s.questions().size() == 2).findFirst().orElseThrow();
            assertThat(choice.questions().stream().map(q -> q.objective().anchor().objective()).toList()).doesNotHaveDuplicates();
            assertThat(choice.questions().stream().map(q -> q.content().minutes()).distinct().count()).isEqualTo(1);
            assertThat(slots).anyMatch(s -> s.first().content().kind() == Kind.GRAPHICAL);
        }
        var original = outcome.sets().get(0).get(0);
        var replacement = optimizer.replacement(blueprint(9), bank, original, printed);
        assertThat(replacement.questions()).hasSameSizeAs(original.questions());
        assertThat(replacement.first().content().kind()).isEqualTo(original.first().content().kind());
        assertThat(printed).doesNotContainAnyElementsOf(replacement.questions());
    }

    @Test
    void reportsRealInfeasibilityForTimeAndSourceRepetition() {
        var bank = IntStream.rangeClosed(1, 10).mapToObj(this::question).toList();
        assertThat(optimizer.solve(blueprint(8), bank).status()).isEqualTo(CpSolverStatus.INFEASIBLE);
        var noDistinctSources = bank.stream().map(q -> {
            var c = q.content();
            return new Question(q.id(), q.objective(), q.bank(), q.status(), q.origin(), q.authorId(),
                    new Content(c.type(), c.kind(), c.difficulty(), c.marks(), c.minutes(), c.template(), "same-source",
                            c.prompt(), c.answer(), c.rubric(), c.options(), c.graph()), 0, false, false);
        }).toList();
        assertThat(optimizer.solve(blueprint(9), noDistinctSources).status()).isEqualTo(CpSolverStatus.INFEASIBLE);
    }

    private Blueprint blueprint(int time) {
        return new Blueprint(new Scope(1L, 1L, 1L), "board/8/math", null, "Assessment", "", 5, time, 2, 7, 0,
                Map.of("algebra", 3, "charts", 2), Map.of(Difficulty.MEDIUM, 5),
                List.of(new Rule(Type.SHORT_ANSWER, 2, 1, 0), new Rule(Type.LONG_ANSWER, 3, 1, 1)),
                Map.of(Kind.GRAPHICAL, 1));
    }

    private Question question(int number) {
        boolean graph = number <= 4;
        var chapter = graph ? "charts" : "algebra";
        var objective = new Objective(number, new Anchor("board", "8", "math", chapter, chapter,
                "objective-" + number, "Objective " + number, "Curriculum"));
        int marks = graph ? 2 : 3;
        return new Question(number, objective, Bank.SCHOOL, "APPROVED", "MANUAL", 1,
                new Content(graph ? Type.SHORT_ANSWER : Type.LONG_ANSWER, graph ? Kind.GRAPHICAL : Kind.NUMERICAL,
                        Difficulty.MEDIUM, marks, graph ? 4 : 5, "template-" + number, "source-" + number,
                        "Prompt " + number, "Answer", List.of(new Rubric("Criterion", marks)), List.of(), null),
                0, false, false);
    }
}
