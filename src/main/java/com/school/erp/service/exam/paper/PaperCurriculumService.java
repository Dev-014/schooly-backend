package com.school.erp.service.exam.paper;

import com.school.erp.dto.exam.paper.PaperModels.*;
import com.school.erp.exception.BadRequestException;
import com.school.erp.exception.ConflictException;
import com.school.erp.exception.ForbiddenException;
import com.school.erp.security.AuthenticatedUser;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

import static com.school.erp.service.exam.paper.QuestionPaperService.actor;
import static com.school.erp.service.exam.paper.QuestionPaperService.central;
import static com.school.erp.service.exam.paper.QuestionPaperService.code;
import static com.school.erp.service.exam.paper.QuestionPaperService.school;

@Service
@RequiredArgsConstructor
public class PaperCurriculumService {
    private final CurriculumPackStore packs;
    private final PaperStore store;
    private final PaperOptimizer optimizer;
    private final QuestionPaperService papers;

    public List<PackSummary> centralPacks() {
        platformCurator();
        return packs.list(false).stream().map(CurriculumPackStore.Pack::summary).toList();
    }

    @Transactional
    public PackSummary importPack(CurriculumImport input) {
        var curator = platformCurator();
        String key = input.key().strip().toLowerCase(Locale.ROOT);
        if (!key.matches("[a-z0-9][a-z0-9_-]{0,79}")) throw new BadRequestException("Invalid curriculum package key.");
        var config = input.configuration();
        String board = code(config.board()), grade = code(config.grade()), subject = code(config.subject());
        String curriculum = String.join("/", board, grade, subject);
        var anchors = input.objectives().stream().map(QuestionPaperService::normalizeAnchor).toList();
        var chapterTitles = new HashMap<String, String>();
        var anchorsByCode = new LinkedHashMap<String, Anchor>();
        for (Anchor a : anchors) {
            String existingTitle = chapterTitles.putIfAbsent(a.chapter(), a.chapterTitle());
            if (!QuestionPaperService.curriculum(a).equals(curriculum)
                    || anchorsByCode.putIfAbsent(anchorKey(a.chapter(), a.objective()), a) != null
                    || (existingTitle != null && !existingTitle.equals(a.chapterTitle()))) {
                throw new BadRequestException("Objectives must have unique codes, consistent chapter titles and the package's curriculum.");
            }
        }
        Set<String> presetKeys = new HashSet<>();
        var presets = new ArrayList<Preset>();
        for (Preset preset : config.presets()) {
            String presetKey = code(preset.key());
            if (!presetKeys.add(presetKey) || !chapterTitles.keySet().containsAll(preset.chapters().keySet())) {
                throw new BadRequestException("Presets need unique keys and chapters from this curriculum.");
            }
            var normalized = new Preset(presetKey, preset.name().strip(), preset.instructions(), preset.total(),
                    preset.minutes(), preset.chapters(), preset.difficulty(), preset.rules(), preset.minimumKinds());
            optimizer.validate(normalized.blueprint(null, curriculum, null, 1));
            presets.add(normalized);
        }
        Set<String> itemKeys = new HashSet<>();
        var items = new ArrayList<ImportQuestion>();
        for (ImportQuestion q : input.questions()) {
            String item = q.key().strip();
            String chapter = code(q.chapter()), objective = code(q.objective());
            if (!itemKeys.add(item) || !anchorsByCode.containsKey(anchorKey(chapter, objective))) {
                throw new BadRequestException("Questions need unique item keys and a matching syllabus objective.");
            }
            items.add(new ImportQuestion(item, chapter, objective, papers.validateContent(q.content())));
        }
        long packId;
        try {
            packId = packs.insert(key, input.name().strip(), curriculum,
                    new CurriculumConfig(board, grade, subject, config.subjectAliases().stream().map(PaperCurriculumService::label).distinct().toList(), presets),
                    curator.userId());
            var ids = new HashMap<String, Long>();
            for (var entry : anchorsByCode.entrySet()) {
                ids.put(entry.getKey(), store.insertObjective(null, null, entry.getValue(), curator.userId()));
            }
            for (ImportQuestion item : items) {
                store.insertPackQuestion(packId, item.key(),
                        new QuestionInput(ids.get(anchorKey(item.chapter(), item.objective())), Bank.CENTRAL, item.content()),
                        curator.userId());
            }
        } catch (DuplicateKeyException e) {
            throw new ConflictException("This package or one of its central objectives already exists. Review the existing curriculum before importing.");
        }
        return packs.get(packId, false).summary();
    }

    public List<PresetCheck> check(long id, boolean includeDrafts) {
        platformCurator();
        return check(packs.get(id, false), includeDrafts);
    }

    @Transactional
    public PackSummary publish(long id) {
        var curator = platformCurator();
        var pack = packs.get(id, true);
        if (pack.published()) return pack.summary();
        var approved = store.centralPackQuestions(pack.id(), false);
        if (approved.isEmpty() || !store.questionsStillApproved(approved.stream().map(Question::id).toList())
                || check(pack, approved).stream().anyMatch(result -> !Set.of("FEASIBLE", "OPTIMAL").contains(result.status()))) {
            throw new ConflictException("Every preset must solve using approved questions before the curriculum can be published.");
        }
        packs.publish(id, curator.userId());
        return packs.get(id, false).summary();
    }

    public QuickSetup setup(Scope scope) {
        var user = actor();
        var academic = papers.requireScope(user, scope);
        var match = packs.match(school(user), scope);
        var options = packs.list(true).stream().filter(pack -> matches(pack.configuration(), academic, match)).toList();
        Long adopted = packs.adopted(school(user), scope);
        Long active = options.stream().filter(pack -> Objects.equals(pack.id(), adopted)).map(CurriculumPackStore.Pack::id)
                .findFirst().orElse(null);
        return new QuickSetup(active, options.stream().map(CurriculumPackStore.Pack::summary).toList());
    }

    @Transactional
    public QuickSetup adopt(AdoptCurriculum input) {
        var user = actor();
        var available = setup(input.scope());
        if (available.packs().stream().noneMatch(option -> option.id() == input.packId())) {
            throw new BadRequestException("Choose a published curriculum that matches this class and subject.");
        }
        var pack = packs.get(input.packId(), false);
        packs.adopt(school(user), input.scope(), pack.id(), user.userId());
        packs.materialize(school(user), input.scope(), pack, user.userId());
        return new QuickSetup(pack.id(), available.packs());
    }

    @Transactional
    public Result generate(QuickGenerate input) {
        var user = actor();
        var setup = setup(input.scope());
        if (setup.activeId() == null) throw new BadRequestException("Ask a school administrator to enable a curriculum for Quick Generate.");
        var pack = packs.get(setup.activeId(), false);
        var preset = pack.configuration().presets().stream().filter(item -> item.key().equals(input.preset())).findFirst()
                .orElseThrow(() -> new BadRequestException("Choose a preset for the school's enabled curriculum."));
        packs.materialize(school(user), input.scope(), pack, user.userId());
        return papers.generateQuick(preset.blueprint(input.scope(), pack.curriculum(), input.examId(), input.seed()), input.previousPaperId());
    }

    private List<PresetCheck> check(CurriculumPackStore.Pack pack, boolean includeDrafts) {
        return check(pack, store.centralPackQuestions(pack.id(), includeDrafts));
    }

    private List<PresetCheck> check(CurriculumPackStore.Pack pack, List<Question> candidates) {
        return pack.configuration().presets().stream().map(preset -> {
            var blueprint = preset.blueprint(null, pack.curriculum(), null, 1);
            var outcome = optimizer.solve(blueprint, candidates);
            if (outcome.sets().isEmpty()) return new PresetCheck(preset.name(), outcome.status().name(), 0, 0, false);
            var slots = outcome.sets().get(0);
            var printed = slots.stream().flatMap(slot -> slot.questions().stream()).toList();
            int spares = 0;
            for (Slot slot : slots) {
                if (optimizer.findReplacement(blueprint, candidates, slot, printed).isPresent()) spares++;
            }
            Set<Long> ids = printed.stream().map(Question::id).collect(Collectors.toSet());
            boolean alternative = spares > 0 || optimizer.canChangePaper(blueprint, candidates, ids);
            return new PresetCheck(preset.name(), outcome.status().name(), spares, slots.size(), alternative);
        }).toList();
    }

    private static boolean matches(CurriculumConfig config, ScopeOption academic, CurriculumPackStore.AcademicMatch match) {
        String grade = match.grade() == null ? label(academic.className()).replaceFirst("^(class|grade|standard)\\s*", "") : match.grade().toString();
        if (grade.equals("xi") && config.grade().equals("11")) grade = "11";
        if (grade.equals("xii") && config.grade().equals("12")) grade = "12";
        return config.grade().equals(grade)
                && (config.subjectAliases().contains(label(academic.subjectName())) || config.subjectAliases().contains(label(match.subjectCode())));
    }

    private static String anchorKey(String chapter, String objective) { return chapter + "/" + objective; }

    private static String label(String value) {
        return value == null ? "" : value.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    private static AuthenticatedUser platformCurator() {
        var user = actor();
        if (!central(user)) throw new ForbiddenException("Platform curriculum administration is required.");
        return user;
    }
}
