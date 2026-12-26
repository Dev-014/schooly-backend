package com.school.erp.service.exam.paper;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.school.erp.dto.exam.paper.PaperModels.*;
import com.school.erp.service.exam.paper.PaperBatchImport.Row;
import com.school.erp.service.exam.paper.PaperBatchImport.Batch;
import com.school.erp.service.exam.paper.PaperTopicMatcher.Selection;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

class PaperTopicMatcherTest {
    private final ObjectMapper json = new ObjectMapper();
    private final PaperTopicMatcher matcher = spy(new PaperTopicMatcher(json, "test"));
    private final List<Objective> topics = List.of(new Objective(7, new Anchor("cbse", "11", "physics",
            "motion", "Motion", "speed", "Calculate speed", "Unit 1")));

    private final Selection subject = new Selection("CBSE", "Class 11", "Physics-I", "SUBJECT", null, null);

    private Content question(String prompt) {
        return new Content(Type.SHORT_ANSWER, Kind.CONCEPTUAL, Difficulty.EASY, 1, 2, "example", "",
                prompt, "Distance divided by time.", List.of(new Rubric("State the formula", 1)), List.of(), null);
    }

    @Test
    void exactMatchesStayLocalAndOnlyVerifiedIdsAreReused() throws Exception {
        var rows = Map.of(
                new Row(1, null, Map.of("chapter", "Motion", "topic", "Calculate  speed")), question("Define speed."),
                new Row(2, null, Map.of("chapter", "Travel", "topic", "Pace")), question("How fast is the car moving?"),
                new Row(3, null, Map.of()), question("Describe the change."),
                new Row(4, null, Map.of()), question("Define a molecule."),
                new Row(5, null, Map.of()), question("Which topic is this?"));
        doReturn(json.readTree("""
                {"results":[
                  {"number":2,"status":"MATCH","objectiveId":7},
                  {"number":3,"status":"AMBIGUOUS","objectiveId":null},
                  {"number":4,"status":"OUTSIDE_SYLLABUS","objectiveId":null},
                  {"number":5,"status":"MATCH","objectiveId":800}
                ]}
                """)).when(matcher).request(eq(subject), anyList(), anyList());

        var results = matcher.match(rows, topics, subject);
        assertThat(results.get(1).match()).isEqualTo("EXACT");
        assertThat(results.get(2).objectiveId()).isEqualTo(7);
        assertThat(results.get(3).match()).isEqualTo("AMBIGUOUS");
        assertThat(results.get(4).match()).isEqualTo("OUTSIDE_SYLLABUS");
        assertThat(results.get(5).objectiveId()).isNull();
        verify(matcher).request(eq(subject), eq(topics), argThat(batch -> batch.size() == 4 && batch.stream().noneMatch(q -> q.number() == 1)));
        var repeat = matcher.match(Map.of(new Row(8, null, Map.of("chapter", "Travel", "topic", "Pace")),
                question("How fast is the car moving?")), topics, subject);
        assertThat(repeat.get(8).objectiveId()).isEqualTo(7);
        verify(matcher, times(1)).request(eq(subject), anyList(), anyList());
    }

    @Test
    void selectedTopicChecksConflictingAndMissingLabelsAndKeepsExactMatchesLocal() throws Exception {
        var pilot = CentralPilot.CBSE_PHYSICS.subjects().get(1);
        var rows = Map.of(
                new Row(1, null, Map.of("topic", "speed")), question("Define speed."),
                new Row(2, null, Map.of("chapter", "Waves", "topic", "speed")), question("What is a wavelength?"),
                new Row(3, null, Map.of()), question("How fast does the car move?"));
        var batch = new Batch(null, pilot.bankKey(), Bank.CENTRAL, false, List.copyOf(rows.keySet()), "motion", 7L);
        var selected = Selection.from(pilot, batch, topics.get(0).anchor());
        assertThat(selected).isEqualTo(new Selection("CBSE", "Class 11", "Physics-2", "TOPIC", "Motion", "Calculate speed"));
        doReturn(json.readTree("""
                {"results":[
                  {"number":2,"status":"OUTSIDE_SYLLABUS","objectiveId":null},
                  {"number":3,"status":"MATCH","objectiveId":7}
                ]}
                """)).when(matcher).request(eq(selected), eq(topics), anyList());
        var results = matcher.match(rows, topics, selected);
        assertThat(results.get(1).match()).isEqualTo("EXACT");
        assertThat(results.get(2).error()).contains("selected topic");
        assertThat(results.get(2).objectiveId()).isNull();
        assertThat(results.get(3).objectiveId()).isEqualTo(7);
        verify(matcher).request(eq(selected), eq(topics), argThat(batchRows ->
                batchRows.size() == 2 && batchRows.stream().noneMatch(q -> q.number() == 1)));
    }

    @Test
    void providerFailureLeavesUnresolvedRowsUncheckedByTheModel() throws Exception {
        doThrow(new IOException("unavailable")).when(matcher).request(eq(subject), anyList(), anyList());
        var result = matcher.match(Map.of(new Row(1, null, Map.of()), question("What is speed?")), topics, subject).get(1);
        assertThat(result.match()).isEqualTo("UNAVAILABLE");
        assertThat(result.objectiveId()).isNull();
        assertThat(result.error()).isNotBlank();
    }
}
