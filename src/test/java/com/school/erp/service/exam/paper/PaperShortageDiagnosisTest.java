package com.school.erp.service.exam.paper;

import com.school.erp.dto.exam.paper.PaperModels.*;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

class PaperShortageDiagnosisTest {

    private static Question question(long id, String chapter, Type type, Kind kind, Difficulty difficulty, int marks, int minutes) {
        var anchor = new Anchor("cbse", "11", "physics-i-042-en-2026-27", chapter, chapter, "obj-" + id, "Objective " + id, "Ref");
        var content = new Content(type, kind, difficulty, marks, minutes, "tpl-" + id, "", "Prompt " + id, "Answer " + id,
                List.of(new Rubric("Criterion", marks)), List.of(), null);
        return new Question(id, new Objective(id, anchor), Bank.CENTRAL, "APPROVED", "MANUAL", 1L, content, 0, false, false);
    }

    @Test
    void reportsConcreteShortagesForChaptersChoicesDurationAndTasks() {
        var candidates = List.of(
                question(1, "units", Type.LONG_ANSWER, Kind.DERIVATION, Difficulty.HARD, 5, 11),
                question(2, "units", Type.LONG_ANSWER, Kind.NUMERICAL, Difficulty.HARD, 5, 11),
                question(3, "units", Type.SHORT_ANSWER, Kind.CONCEPTUAL, Difficulty.MEDIUM, 3, 5)
        );
        var blueprint = new Blueprint(
                null, "cbse/11/physics-i-042-en-2026-27", null, "Quarterly", "",
                13, 10, 1, 1, 0,
                Map.of("gravitation", 5, "units", 8),
                Map.of(Difficulty.HARD, 10, Difficulty.MEDIUM, 3),
                List.of(new Rule(Type.LONG_ANSWER, 5, 2, 1), new Rule(Type.SHORT_ANSWER, 3, 1, 0)),
                Map.of(Kind.CONCEPTUAL, 4)
        );

        String message = QuestionPaperService.diagnoseInfeasible(blueprint, candidates);
        assertTrue(message.contains("gravitation"));
        assertTrue(message.contains("0 approved questions"));
        assertTrue(message.contains("Long answer (5m): need 3"));
        assertTrue(message.contains("Duration too short"));
        assertTrue(message.contains("Conceptual task: need 4"));
    }
}
