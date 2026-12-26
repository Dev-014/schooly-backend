package com.school.erp.service.exam.paper;

import com.school.erp.dto.exam.paper.PaperModels.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaperPdfTemplateTest {

    private static Question makeQuestion(long id, Type type, int marks, List<Option> options, String prompt) {
        var anchor = new Anchor("cbse", "11", "physics-i-042-en-2026-27", "units", "Units and Measurements",
                "obj-" + id, "Objective " + id, "NCERT");
        var content = new Content(type, Kind.CONCEPTUAL, Difficulty.MEDIUM, marks, 5, "tpl-" + id, "",
                prompt, "Model answer " + id, List.of(new Rubric("Key step " + id, marks)), options, null);
        return new Question(id, new Objective(id, anchor), Bank.CENTRAL, "APPROVED", "MANUAL", 1L, content, 0, false, false);
    }

    @Test
    void rendersStudentPaperAndMarkingSchemeInFormalTemplate() throws Exception {
        var mcq = makeQuestion(1, Type.MCQ, 1, List.of(
                new Option("Meter", "", true),
                new Option("Second", "Time unit", false),
                new Option("Kilogram", "Mass unit", false),
                new Option("Kelvin", "Temp unit", false)
        ), "Which is the SI unit of length?");
        var sa1 = makeQuestion(2, Type.SHORT_ANSWER, 2, List.of(), "Define dimensional analysis.");
        var sa2 = makeQuestion(3, Type.SHORT_ANSWER, 2, List.of(), "State the principle of homogeneity.");
        var la = makeQuestion(4, Type.LONG_ANSWER, 5, List.of(), "Derive the error propagation formula.");

        var blueprint = new Blueprint(
                null, "cbse/11/physics-i-042-en-2026-27", null, "Unit Test 2", "Attempt all questions.",
                8, 90, 1, 1, 0,
                Map.of("units", 8), Map.of(Difficulty.MEDIUM, 8),
                List.of(new Rule(Type.MCQ, 1, 1, 0), new Rule(Type.SHORT_ANSWER, 2, 1, 1), new Rule(Type.LONG_ANSWER, 5, 1, 0)),
                Map.of()
        );
        var snapshot = new Snapshot(
                blueprint,
                List.of(List.of(new Slot(List.of(mcq)), new Slot(List.of(sa1, sa2)), new Slot(List.of(la)))),
                "Man Mandir School", "Class 11", "Physics-I", "CBSE"
        );
        var paper = new Paper(10L, "APPROVED", 1L, null, false, false, snapshot);

        var renderer = new PaperPdf("");
        byte[] studentBytes = renderer.render(paper, 1, false);
        byte[] keyBytes = renderer.render(paper, 1, true);

        try (var doc = Loader.loadPDF(studentBytes)) {
            String text = new PDFTextStripper().getText(doc);
            assertTrue(text.contains("Man Mandir School"));
            assertTrue(text.contains("Unit Test 2"));
            assertTrue(text.contains("Class – Class 11"));
            assertTrue(text.contains("Subject – Physics-I"));
            assertTrue(text.contains("Time – 1 Hr 30 Min"));
            assertTrue(text.contains("M.M. - 8"));
            assertTrue(text.contains("MCQ"));
            assertTrue(text.contains("SHORT ANSWER"));
            assertTrue(text.contains("LONG ANSWER"));
            assertTrue(text.contains("Q. 1 -"));
            assertTrue(text.contains("Option (A) Meter"));
            assertTrue(text.contains("OR"));
            assertTrue(text.contains("(5)"));
            assertTrue(text.contains("1 / 1"));
            assertFalse(text.contains("Model answer 1"));
        }

        try (var doc = Loader.loadPDF(keyBytes)) {
            String text = new PDFTextStripper().getText(doc);
            assertTrue(text.contains("Marking Scheme"));
            assertTrue(text.contains("[Correct]"));
            assertTrue(text.contains("Answer: Model answer 1"));
            assertTrue(text.contains("[5] Key step 4"));
        }
    }
}
