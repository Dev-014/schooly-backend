package com.school.erp.service.exam.paper;

import com.google.ortools.Loader;
import com.google.ortools.sat.*;
import com.school.erp.dto.exam.paper.PaperModels.*;
import com.school.erp.exception.BadRequestException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;

@Slf4j
@Component
public class PaperOptimizer {
    private static final int MAX_BUNDLES = 12_000;

    record Outcome(CpSolverStatus status, List<List<Slot>> sets) {}
    private record WeightedSlot(Slot slot, BoolVar selected) {}
    private record Shape(String chapter, Difficulty difficulty, Type type, Kind kind, int marks, int options) {}

    @EventListener(ApplicationReadyEvent.class)
    void warmNativeLibraries() {
        var loader = new Thread(() -> {
            try {
                Loader.loadNativeLibraries();
            } catch (LinkageError | RuntimeException error) {
                log.error("Question paper solver could not initialize its native libraries", error);
            }
        }, "paper-optimizer-startup");
        loader.setDaemon(true);
        loader.start();
    }

    public void validate(Blueprint blueprint) {
        int ruleMarks = blueprint.rules().stream().mapToInt(r -> r.marks() * r.count()).sum();
        int count = blueprint.rules().stream().mapToInt(Rule::count).sum();
        if (blueprint.total() != ruleMarks
                || blueprint.chapters().values().stream().mapToLong(Integer::longValue).sum() != ruleMarks
                || blueprint.difficulty().values().stream().mapToLong(Integer::longValue).sum() != ruleMarks) {
            throw new BadRequestException("Chapter marks, difficulty marks and question rules must each add up to total marks.");
        }
        if (count > 100 || blueprint.minimumKinds().values().stream().mapToLong(Integer::longValue).sum() > count
                || blueprint.rules().stream().anyMatch(r -> r.choices() > r.count() || (r.type() == Type.MCQ && r.choices() > 0))
                || blueprint.rules().stream().map(r -> List.of(r.type(), r.marks())).distinct().count() != blueprint.rules().size()) {
            throw new BadRequestException("Use at most 100 slots, one rule per type and mark value, and choices only within written-answer slots.");
        }
    }

    boolean structurallyFeasible(Blueprint blueprint) {
        if (blueprint.rules().stream().mapToInt(Rule::count).sum() > blueprint.minutes()) return false;
        Loader.loadNativeLibraries();
        var model = new CpModel();
        var supply = new TreeMap<Integer, Integer>();
        blueprint.rules().forEach(rule -> supply.merge(rule.marks(), rule.count(), Integer::sum));
        for (Collection<Integer> targets : List.of(blueprint.chapters().values(), blueprint.difficulty().values())) {
            var allocations = new TreeMap<Integer, LinearExprBuilder>();
            for (int target : targets) {
                var distributed = LinearExpr.newBuilder();
                supply.forEach((marks, available) -> {
                    var slots = model.newIntVar(0, Math.min(available, target / marks), "");
                    distributed.addTerm(slots, marks);
                    allocations.computeIfAbsent(marks, ignored -> LinearExpr.newBuilder()).add(slots);
                });
                model.addEquality(distributed, target);
            }
            supply.forEach((marks, count) -> model.addEquality(allocations.get(marks), count));
        }
        var solver = new CpSolver();
        solver.getParameters().setNumSearchWorkers(1).setMaxTimeInSeconds(0.5);
        var status = solver.solve(model);
        return status == CpSolverStatus.OPTIMAL || status == CpSolverStatus.FEASIBLE;
    }

    Outcome solve(Blueprint blueprint, List<Question> bank) {
        return solve(blueprint, bank, Set.of());
    }

    boolean canChangePaper(Blueprint blueprint, List<Question> bank, Set<Long> priorIds) {
        return !solve(blueprint, bank, priorIds).sets().isEmpty();
    }

    Outcome solve(Blueprint blueprint, List<Question> bank, Set<Long> priorIds) {
        validate(blueprint);
        List<Slot> bundles = bundles(blueprint, bank);
        if (bundles.isEmpty()) return new Outcome(CpSolverStatus.INFEASIBLE, List.of());
        Loader.loadNativeLibraries();
        CpModel model = new CpModel();
        var objective = LinearExpr.newBuilder();
        var random = new Random(blueprint.seed());
        var models = new ArrayList<List<WeightedSlot>>();
        var printedIds = new HashMap<Long, LinearExprBuilder>();
        var printedTemplates = new HashMap<String, LinearExprBuilder>();
        var printedSources = new HashMap<String, LinearExprBuilder>();
        var printedPrompts = new HashMap<String, LinearExprBuilder>();
        Map<Shape, LinearArgument> baseline = new HashMap<>();
        for (int set = 0; set < blueprint.sets(); set++) {
            var slots = new ArrayList<WeightedSlot>();
            var shapes = new HashMap<Shape, LinearExprBuilder>();
            for (var bundle : bundles) {
                var selected = model.newBoolVar("set" + set + "_" + slots.size());
                slots.add(new WeightedSlot(bundle, selected));
                shapes.computeIfAbsent(shape(bundle), ignored -> LinearExpr.newBuilder()).add(selected);
                int usage = bundle.questions().stream().mapToInt(q -> Math.min(q.uses(), 100)).sum();
                objective.addTerm(selected, random.nextInt(40) - 100L * usage);
                for (Question q : bundle.questions()) {
                    printedIds.computeIfAbsent(q.id(), ignored -> LinearExpr.newBuilder()).add(selected);
                    printedTemplates.computeIfAbsent(template(q), ignored -> LinearExpr.newBuilder()).add(selected);
                    printedPrompts.computeIfAbsent(prompt(q), ignored -> LinearExpr.newBuilder()).add(selected);
                    if (!source(q).isBlank()) {
                        printedSources.computeIfAbsent(source(q), ignored -> LinearExpr.newBuilder()).add(selected);
                    }
                }
            }
            for (var entry : shapes.entrySet()) {
                if (set == 0) baseline.put(entry.getKey(), entry.getValue());
                else model.addEquality(entry.getValue(), baseline.get(entry.getKey()));
            }
            if (!priorIds.isEmpty()) {
                model.addGreaterOrEqual(sum(slots, slot -> slot.questions().stream().anyMatch(q -> !priorIds.contains(q.id())), ignored -> 1), 1);
            }
            model.addLessOrEqual(sum(slots, ignored -> true, s -> s.first().content().minutes()), blueprint.minutes());
            blueprint.chapters().forEach((chapter, marks) ->
                    model.addEquality(sum(slots, s -> chapter(s.first()).equals(chapter), s -> s.first().content().marks()), marks));
            blueprint.difficulty().forEach((level, marks) ->
                    model.addEquality(sum(slots, s -> s.first().content().difficulty() == level, s -> s.first().content().marks()), marks));
            for (Rule rule : blueprint.rules()) {
                model.addEquality(sum(slots, s -> matches(s.first(), rule), ignored -> 1), rule.count());
                model.addEquality(sum(slots, s -> matches(s.first(), rule) && s.questions().size() == 2, ignored -> 1), rule.choices());
            }
            for (Kind kind : Kind.values()) {
                LinearArgument count = sum(slots, s -> s.first().content().kind() == kind, ignored -> 1);
                model.addGreaterOrEqual(count, blueprint.minimumKinds().getOrDefault(kind, 0));
                BoolVar represented = model.newBoolVar("kind_" + set + "_" + kind);
                model.addGreaterOrEqual(count, represented);
                objective.addTerm(represented, 12_000_000);
            }
            models.add(slots);
        }
        printedIds.values().forEach(used -> model.addLessOrEqual(used, 1));
        printedTemplates.values().forEach(used -> model.addLessOrEqual(used, 1));
        printedSources.values().forEach(used -> model.addLessOrEqual(used, 1));
        printedPrompts.values().forEach(used -> model.addLessOrEqual(used, 1));
        model.maximize(objective);

        var solver = new CpSolver();
        solver.getParameters().setNumSearchWorkers(1).setMaxTimeInSeconds(4).setRandomSeed(blueprint.seed() & Integer.MAX_VALUE);
        CpSolverStatus status = solver.solve(model);
        if (status != CpSolverStatus.OPTIMAL && status != CpSolverStatus.FEASIBLE) return new Outcome(status, List.of());
        return new Outcome(status, models.stream().map(slots -> slots.stream()
                .filter(s -> solver.booleanValue(s.selected())).map(WeightedSlot::slot)
                .sorted(Comparator.comparingInt((Slot s) -> s.first().content().type().ordinal())
                        .thenComparingInt(s -> s.first().content().marks()).thenComparing(s -> chapter(s.first()))
                        .thenComparing(s -> s.first().content().difficulty()).thenComparing(s -> s.first().content().kind())
                        .thenComparingInt(s -> s.questions().size()).thenComparingLong(s -> s.first().id()))
                .toList()).toList());
    }

    Slot replacement(Blueprint blueprint, List<Question> bank, Slot original, List<Question> printed) {
        return findReplacement(blueprint, bank, original, printed)
                .orElseThrow(() -> new BadRequestException("No unused replacement preserves this slot's blueprint and time limit."));
    }

    Optional<Slot> findReplacement(Blueprint blueprint, List<Question> bank, Slot original, List<Question> printed) {
        var ids = printed.stream().map(Question::id).collect(Collectors.toSet());
        var templates = printed.stream().map(PaperOptimizer::template).collect(Collectors.toSet());
        var prompts = printed.stream().map(PaperOptimizer::prompt).collect(Collectors.toSet());
        var sources = printed.stream().map(PaperOptimizer::source).filter(s -> !s.isBlank()).collect(Collectors.toSet());
        var pool = bank.stream().filter(q -> !ids.contains(q.id()) && !templates.contains(template(q))
                        && !sources.contains(source(q)) && !prompts.contains(prompt(q)) && q.content().minutes() <= original.first().content().minutes()
                        && shape(new Slot(List.of(q))).equals(shape(new Slot(List.of(original.first())))))
                .toList();
        return bundles(blueprint, pool).stream().filter(s -> shape(s).equals(shape(original)))
                .min(Comparator.comparingInt(s -> s.questions().stream().mapToInt(Question::uses).sum()));
    }

    private static List<Slot> bundles(Blueprint blueprint, List<Question> bank) {
        var result = new ArrayList<Slot>();
        var eligible = bank.stream().filter(q -> blueprint.chapters().containsKey(chapter(q))
                && blueprint.difficulty().containsKey(q.content().difficulty())
                && blueprint.rules().stream().anyMatch(r -> matches(q, r))).toList();
        var groups = eligible.stream().collect(Collectors.groupingBy(q -> shape(new Slot(List.of(q))),
                LinkedHashMap::new, Collectors.toList()));
        for (var group : groups.values()) {
            boolean choices = blueprint.rules().stream().anyMatch(r -> r.choices() > 0 && matches(group.get(0), r));
            for (int i = 0; i < group.size(); i++) {
                Question first = group.get(i);
                result.add(new Slot(List.of(first)));
                if (!choices) continue;
                for (int j = i + 1; j < group.size(); j++) {
                    Question second = group.get(j);
                    if (first.content().minutes() == second.content().minutes()
                            && !first.objective().anchor().objective().equals(second.objective().anchor().objective())
                            && !template(first).equals(template(second))
                            && !prompt(first).equals(prompt(second))
                            && (source(first).isBlank() || !source(first).equals(source(second)))) {
                        result.add(new Slot(List.of(first, second)));
                        if (result.size() > MAX_BUNDLES) {
                            throw new BadRequestException("Too many compatible internal choices. Narrow the blueprint or use more specific mark bands.");
                        }
                    }
                }
            }
        }
        return result;
    }

    static String chapter(Question question) { return question.objective().anchor().chapter(); }
    static String template(Question question) { return question.content().template(); }
    static String prompt(Question question) {
        return question.content().prompt().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").strip();
    }

    static String source(Question question) { return Objects.requireNonNullElse(question.content().sourceItem(), ""); }

    private static boolean matches(Question question, Rule rule) {
        return question.content().type() == rule.type() && question.content().marks() == rule.marks();
    }

    private static Shape shape(Slot slot) {
        var first = slot.first();
        var content = first.content();
        return new Shape(chapter(first), content.difficulty(), content.type(), content.kind(), content.marks(), slot.questions().size());
    }

    private static LinearArgument sum(List<WeightedSlot> slots, Predicate<Slot> take, ToIntFunction<Slot> weight) {
        var sum = LinearExpr.newBuilder();
        slots.stream().filter(s -> take.test(s.slot())).forEach(s -> sum.addTerm(s.selected(), weight.applyAsInt(s.slot())));
        return sum;
    }
}
