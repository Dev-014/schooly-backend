package com.school.erp.service.exam.paper;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.school.erp.dto.exam.paper.PaperModels.*;
import com.school.erp.exception.BadRequestException;
import com.school.erp.exception.ForbiddenException;
import com.school.erp.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.apache.commons.csv.CSVFormat;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static com.school.erp.service.exam.paper.QuestionPaperService.*;

@Service
@RequiredArgsConstructor
public class PaperBatchImport {
    private static final int MAX_ROWS = 200;
    private static final int MAX_FILE_BYTES = 2_000_000;
    private final PaperStore store;
    private final QuestionPaperService papers;
    private final ObjectMapper json;
    private final Validator validator;
    private final PaperTopicMatcher matcher;

    public record Row(@Min(1) int number, @Positive Long objectiveId, @NotNull Map<String, Object> fields) {}
    public record Batch(Scope scope, @NotBlank @Size(max = 152) String curriculum, Bank bank, boolean commit,
                        @NotNull @Size(min = 1, max = MAX_ROWS) List<@Valid @NotNull Row> rows,
                        @Size(max = 50) String chapter, @Positive Long topicId) {
        public Batch(Scope scope, String curriculum, Bank bank, boolean commit, List<Row> rows) {
            this(scope, curriculum, bank, commit, rows, null, null);
        }
    }
    public record RowCheck(int number, String error, Long objectiveId, String match) {
        public RowCheck(int number, String error) {
            this(number, error, null, null);
        }
    }
    public record BatchResult(List<RowCheck> rows, int saved) {}

    public List<Row> read(MultipartFile file) {
        if (file.isEmpty() || file.getSize() > MAX_FILE_BYTES) throw new BadRequestException("Choose a file between 1 byte and 2 MB.");
        String name = Objects.requireNonNullElse(file.getOriginalFilename(), "").toLowerCase(Locale.ROOT);
        try {
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(file.getBytes())).toString();
            if (text.startsWith("\ufeff")) text = text.substring(1);
            if (name.endsWith(".csv")) return csv(text);
            if (!name.endsWith(".json")) throw new BadRequestException("Choose a CSV or JSON file.");
            JsonNode input = json.readTree(text);
            if (input != null && input.isObject()) input = input.get("rows");
            if (input == null || !input.isArray()) throw new BadRequestException("Use a JSON array or an object with a rows array.");
            var rows = new ArrayList<Row>();
            for (JsonNode node : input) append(rows, rows.size() + 1, node);
            return nonEmpty(rows);
        } catch (IOException | UncheckedIOException | IllegalArgumentException e) {
            throw new BadRequestException("The file is invalid. Check its headers, commas, quotes or JSON syntax.");
        }
    }

    @Transactional
    public BatchResult syllabus(Batch batch) {
        checkRowNumbers(batch.rows());
        var user = actor();
        Scope scope = importScope(user, batch.scope());
        String[] codes = batch.curriculum().split("/", -1);
        if (codes.length != 3) throw new BadRequestException("Provide board, grade and subject codes.");
        String board = code(codes[0]), grade = code(codes[1]), subject = code(codes[2]);
        if (central(user)) requirePilotSubject(String.join("/", board, grade, subject), true);
        if (batch.commit()) store.lockBatch(user.schoolId(), scope);
        var existing = store.objectives(user.schoolId(), scope).stream()
                .map(Objective::anchor).filter(a -> curriculum(a).equals(String.join("/", board, grade, subject))).toList();
        var titles = new HashMap<String, String>();
        var keys = new HashSet<String>();
        existing.forEach(a -> { titles.put(a.chapter(), a.chapterTitle()); keys.add(a.chapter() + "/" + a.objective()); });
        var accepted = new ArrayList<Anchor>();
        var checks = new ArrayList<RowCheck>();
        for (Row row : batch.rows()) {
            try {
                JsonNode fields = json.valueToTree(row.fields());
                var anchor = new Anchor(board, grade, subject, text(fields, "chapter"), text(fields, "chapter_title"),
                        text(fields, "topic"), text(fields, "topic_text"), text(fields, "reference"));
                validate(anchor);
                anchor = normalizeAnchor(anchor);
                String key = anchor.chapter() + "/" + anchor.objective();
                String title = titles.get(anchor.chapter());
                if (title != null && !title.equals(anchor.chapterTitle())) throw new BadRequestException("Use the same title for this chapter code.");
                if (!keys.add(key)) throw new BadRequestException("This chapter and topic already exist in the syllabus or file.");
                titles.put(anchor.chapter(), anchor.chapterTitle());
                accepted.add(anchor);
                checks.add(new RowCheck(row.number(), null));
            } catch (BadRequestException e) {
                checks.add(new RowCheck(row.number(), e.getMessage()));
            }
        }
        if (!batch.commit() || accepted.size() != batch.rows().size()) return new BatchResult(checks, 0);
        accepted.forEach(a -> store.insertObjective(user.schoolId(), scope, a, user.userId()));
        return new BatchResult(checks, accepted.size());
    }

    public BatchResult preview(Batch batch) {
        if (batch.commit() || !central(actor())) throw new ForbiddenException("Only central question previews can match topics.");
        return questions(batch, true);
    }

    @Transactional
    public BatchResult questions(Batch batch) {
        return questions(batch, false);
    }

    private BatchResult questions(Batch batch, boolean matchTopics) {
        checkRowNumbers(batch.rows());
        var user = actor();
        Scope scope = importScope(user, batch.scope());
        if (batch.bank() == null || central(user) != (batch.bank() == Bank.CENTRAL)) {
            throw new ForbiddenException("Choose a bank available in your current workspace.");
        }
        var subject = central(user) ? requirePilotSubject(batch.curriculum(), false) : null;
        if ((batch.topicId() != null && batch.chapter() == null) || (batch.chapter() != null && (subject == null || batch.chapter().isBlank()))) {
            throw new BadRequestException("Choose a chapter from the selected central subject.");
        }
        String syllabusKey = subject == null ? batch.curriculum() : subject.syllabusKey();
        if (batch.commit()) store.lockBatch(user.schoolId(), scope);
        var eligible = store.objectives(user.schoolId(), scope).stream()
                .filter(item -> curriculum(item.anchor()).equals(syllabusKey))
                .filter(item -> batch.chapter() == null || batch.chapter().equals(item.anchor().chapter()))
                .filter(item -> batch.topicId() == null || batch.topicId().equals(item.id()))
                .toList();
        if (subject != null && eligible.isEmpty() && batch.chapter() == null) {
            throw new BadRequestException("Import the syllabus for this subject first.");
        }
        var ids = new HashSet<Long>();
        eligible.forEach(item -> ids.add(item.id()));
        var prompts = new HashSet<String>();
        store.importPrompts(user.schoolId(), scope, user.userId(), batch.bank(), batch.curriculum(), syllabusKey)
                .stream().map(PaperBatchImport::promptKey).forEach(prompts::add);
        var accepted = new ArrayList<QuestionInput>();
        var checks = new LinkedHashMap<Integer, RowCheck>();
        var pending = new LinkedHashMap<Row, Content>();
        for (Row row : batch.rows()) {
            try {
                if (!matchTopics && !ids.contains(row.objectiveId())) {
                    throw new BadRequestException(subject == null ? "Confirm a topic from this syllabus."
                            : "Choose a topic within the selected subject and chapter.");
                }
                var content = papers.validateContent(content(json.valueToTree(row.fields())));
                if (!prompts.add(promptKey(content.prompt()))) throw new BadRequestException("This question already exists in the selected bank or file.");
                if (matchTopics) pending.put(row, content);
                else {
                    accepted.add(new QuestionInput(row.objectiveId(), batch.bank(), content));
                    checks.put(row.number(), new RowCheck(row.number(), null));
                }
            } catch (BadRequestException e) {
                checks.put(row.number(), new RowCheck(row.number(), e.getMessage()));
            }
        }
        if (matchTopics && !pending.isEmpty()) {
            if (eligible.isEmpty()) throw new BadRequestException("Choose a chapter and topic from this subject's syllabus.");
            var selection = PaperTopicMatcher.Selection.from(subject, batch, eligible.get(0).anchor());
            checks.putAll(matcher.match(pending, eligible, selection));
        }
        var results = batch.rows().stream().map(row -> checks.get(row.number())).toList();
        if (!batch.commit() || accepted.size() != batch.rows().size()) return new BatchResult(results, 0);
        accepted.forEach(q -> store.insertQuestion(q, user.userId(), "MANUAL"));
        return new BatchResult(results, accepted.size());
    }

    private Scope importScope(AuthenticatedUser user, Scope scope) {
        if (!central(user)) return papers.requireScope(user, scope).scope();
        if (scope != null) throw new BadRequestException("Central imports do not take a school academic scope.");
        return null;
    }

    static PilotSubject requirePilotSubject(String key, boolean syllabus) {
        return CentralPilot.CBSE_PHYSICS.subjects().stream()
                .filter(subject -> (syllabus ? subject.syllabusKey() : subject.bankKey()).equals(key))
                .findFirst().orElseThrow(() -> new BadRequestException("Choose CBSE Class 11 Physics-I or Physics-2."));
    }

    private static void checkRowNumbers(List<Row> rows) {
        if (rows.stream().map(Row::number).distinct().count() != rows.size()) {
            throw new BadRequestException("Row numbers must be unique.");
        }
    }

    private List<Row> csv(String text) throws IOException {
        var rows = new ArrayList<Row>();
        var format = CSVFormat.RFC4180.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).get();
        try (var parser = format.parse(new StringReader(text))) {
            var names = parser.getHeaderNames().stream().map(PaperBatchImport::key).toList();
            if (names.isEmpty() || names.contains("") || new HashSet<>(names).size() != names.size()) {
                throw new BadRequestException("Use a header row with unique column names.");
            }
            for (var record : parser) {
                if (record.size() != names.size()) throw new BadRequestException("CSV row " + (record.getRecordNumber() + 1) + " has the wrong number of columns.");
                var fields = json.createObjectNode();
                for (int i = 0; i < names.size(); i++) fields.put(names.get(i), record.get(i).strip());
                append(rows, (int) record.getRecordNumber() + 1, fields);
            }
        }
        return nonEmpty(rows);
    }

    private void append(List<Row> rows, int number, JsonNode node) {
        if (rows.size() >= MAX_ROWS) throw new BadRequestException("Upload up to 200 rows per file.");
        if (!node.isObject()) throw new BadRequestException("Each row must be an object.");
        var fields = json.createObjectNode();
        node.fields().forEachRemaining(entry -> {
            String name = key(entry.getKey());
            if (fields.has(name)) throw new BadRequestException("Row " + number + " repeats the field " + name + ".");
            fields.set(name, entry.getValue());
        });
        rows.add(new Row(number, null, json.convertValue(fields, new TypeReference<Map<String, Object>>() {})));
    }

    private static List<Row> nonEmpty(List<Row> rows) {
        if (rows.isEmpty()) throw new BadRequestException("The file has no data rows.");
        return rows;
    }

    private Content content(JsonNode fields) {
        try {
            JsonNode nested = fields.get("content");
            if (nested != null && !nested.isObject()) throw new BadRequestException("Content must be a JSON object.");
            if (nested != null) return json.treeToValue(nested, Content.class);
            int marks = number(fields, "marks");
            Type type = enumeration(fields, "type", Type.class);
            String correct = text(fields, "correct_option").toUpperCase(Locale.ROOT);
            var options = new ArrayList<Option>();
            String answer = text(fields, "answer");
            if (type == Type.MCQ) {
                for (String letter : List.of("a", "b", "c", "d")) {
                    String option = text(fields, "option_" + letter);
                    boolean isCorrect = correct.equalsIgnoreCase(letter);
                    options.add(new Option(option, text(fields, "rationale_" + letter), isCorrect));
                    if (isCorrect && answer.isBlank()) answer = option;
                    if (isCorrect && !answer.equalsIgnoreCase(option)) throw new BadRequestException("The answer must match the selected correct option.");
                }
            }
            var rubric = jsonCell(fields, "rubric", Rubric[].class);
            String criterion = text(fields, "criterion");
            if (criterion.isBlank() && type == Type.MCQ && marks == 1) {
                criterion = options.stream().filter(Option::correct).map(Option::rationale)
                        .filter(s -> !s.isBlank()).findFirst().orElse(answer);
            }
            return new Content(type, enumeration(fields, "kind", Kind.class), enumeration(fields, "difficulty", Difficulty.class),
                    marks, number(fields, "minutes"), text(fields, "template"), text(fields, "source_item"),
                    text(fields, "prompt"), answer,
                    rubric == null ? List.of(new Rubric(criterion, marks)) : Arrays.asList(rubric),
                    options, jsonCell(fields, "graph", Graph.class));
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw new BadRequestException("Check the question fields. Marks and minutes must be whole numbers, and rubric and graph must use valid JSON.");
        }
    }

    private <T> T jsonCell(JsonNode fields, String key, Class<T> type) throws JsonProcessingException {
        JsonNode value = fields.get(key);
        if (value == null || value.isNull() || (value.isTextual() && value.asText().isBlank())) return null;
        return value.isTextual() ? json.readValue(value.asText(), type) : json.treeToValue(value, type);
    }

    private static String text(JsonNode node, String key) { return node.path(key).asText("").strip(); }

    private static int number(JsonNode node, String key) {
        try { return Integer.parseInt(text(node, key)); }
        catch (NumberFormatException e) { throw new BadRequestException("Enter a whole number for " + key + "."); }
    }

    private static <E extends Enum<E>> E enumeration(JsonNode node, String field, Class<E> type) {
        try { return Enum.valueOf(type, text(node, field).toUpperCase(Locale.ROOT).replaceAll("[ -]+", "_")); }
        catch (IllegalArgumentException e) { throw new BadRequestException("Choose a supported " + field + "."); }
    }

    private void validate(Anchor anchor) {
        validator.validate(anchor).stream().findFirst().ifPresent(error -> {
            throw new BadRequestException(error.getPropertyPath() + " " + error.getMessage() + ".");
        });
    }

    private static String key(String field) {
        return field.strip().replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT).replaceAll("[ -]+", "_");
    }

    private static String promptKey(String prompt) {
        return prompt.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }
}
