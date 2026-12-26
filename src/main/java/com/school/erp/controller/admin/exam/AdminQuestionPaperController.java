package com.school.erp.controller.admin.exam;

import com.school.erp.api.ApiResponse;
import com.school.erp.dto.exam.paper.PaperModels.*;
import com.school.erp.security.PermissionRequired;
import com.school.erp.service.exam.paper.PaperPdf;
import com.school.erp.service.exam.paper.PaperCurriculumService;
import com.school.erp.service.exam.paper.PaperBatchImport;
import org.springframework.web.multipart.MultipartFile;
import com.school.erp.service.exam.paper.QuestionPaperService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.school.erp.service.exam.paper.QuestionPaperService.*;

@RestController
@RequestMapping("/api/v1/admin/exams/papers")
@RequiredArgsConstructor
public class AdminQuestionPaperController {
    private final QuestionPaperService service;
    private final PaperPdf pdf;
    private final PaperCurriculumService curriculum;
    private final PaperBatchImport batchImport;

    @PostMapping(value = "/imports/file", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PermissionRequired({EDIT, SYLLABUS})
    public ApiResponse<List<PaperBatchImport.Row>> readImport(@RequestParam MultipartFile file) {
        return ApiResponse.success(batchImport.read(file), "Import file parsed");
    }

    @PostMapping("/imports/syllabus")
    @PermissionRequired(SYLLABUS)
    public ApiResponse<PaperBatchImport.BatchResult> importSyllabus(@RequestBody @Valid PaperBatchImport.Batch input) {
        return ApiResponse.success(batchImport.syllabus(input), "Syllabus import checked");
    }

    @PostMapping("/imports/questions/preview")
    @PermissionRequired(EDIT)
    public ApiResponse<PaperBatchImport.BatchResult> previewQuestions(@RequestBody @Valid PaperBatchImport.Batch input) {
        return ApiResponse.success(batchImport.preview(input), "Question import checked");
    }

    @PostMapping("/imports/questions")
    @PermissionRequired(EDIT)
    public ApiResponse<PaperBatchImport.BatchResult> importQuestions(@RequestBody @Valid PaperBatchImport.Batch input) {
        return ApiResponse.success(batchImport.questions(input), "Question import checked");
    }

    @GetMapping("/central-packs")
    @PermissionRequired(VIEW)
    public ApiResponse<List<PackSummary>> packs() {
        return ApiResponse.success(curriculum.centralPacks(), "Curriculum packages loaded");
    }

    @PostMapping("/central-packs")
    @PermissionRequired(SYLLABUS)
    public ApiResponse<PackSummary> importPack(@Valid @RequestBody CurriculumImport input) {
        return ApiResponse.success(curriculum.importPack(input), "Curriculum imported as drafts");
    }

    @GetMapping("/central-packs/{id}/check")
    @PermissionRequired(VIEW)
    public ApiResponse<List<PresetCheck>> checkPack(@PathVariable long id,
                                                     @RequestParam(defaultValue = "false") boolean includeDrafts) {
        return ApiResponse.success(curriculum.check(id, includeDrafts), "Curriculum capacity checked");
    }

    @PostMapping("/central-packs/{id}/publish")
    @PermissionRequired(REVIEW)
    public ApiResponse<PackSummary> publish(@PathVariable long id) {
        return ApiResponse.success(curriculum.publish(id), "Curriculum published");
    }

    @GetMapping("/quick-setup")
    @PermissionRequired(VIEW)
    public ApiResponse<QuickSetup> quickSetup(@ModelAttribute Scope scope) {
        return ApiResponse.success(curriculum.setup(scope), "Quick Generate setup loaded");
    }

    @PostMapping("/quick-setup")
    @PermissionRequired(SYLLABUS)
    public ApiResponse<QuickSetup> adopt(@Valid @RequestBody AdoptCurriculum input) {
        return ApiResponse.success(curriculum.adopt(input), "Quick Generate enabled");
    }

    @PostMapping("/quick")
    @PermissionRequired(EDIT)
    public ApiResponse<Result> quickGenerate(@Valid @RequestBody QuickGenerate input) {
        return ApiResponse.success(curriculum.generate(input), "Paper optimization completed");
    }

    @GetMapping("/catalog")
    @PermissionRequired(VIEW)
    public ApiResponse<Catalog> catalog() {
        return ApiResponse.success(service.catalog(), "Paper generator catalog loaded");
    }

    @GetMapping("/central/objectives")
    @PermissionRequired(VIEW)
    public ApiResponse<List<Objective>> centralObjectives(@RequestParam(required = false) String curriculum) {
        return ApiResponse.success(service.centralObjectives(curriculum), "Central syllabus objectives loaded");
    }

    @GetMapping("/central/capacity")
    @PermissionRequired(VIEW)
    public ApiResponse<BankCapacity> centralCapacity(@RequestParam String curriculum) {
        return ApiResponse.success(service.centralCapacity(curriculum), "Central bank capacity loaded");
    }

    @GetMapping("/central/questions")
    @PermissionRequired(VIEW)
    public ApiResponse<List<Question>> centralQuestions(@RequestParam(required = false) String curriculum,
                                                        @RequestParam(required = false) String chapter,
                                                        @RequestParam(required = false) Long topicId,
                                                        @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page) {
        return ApiResponse.success(service.centralQuestions(curriculum, chapter, topicId, page), "Central approved questions loaded");
    }

    @GetMapping("/central/papers")
    @PermissionRequired(VIEW)
    public ApiResponse<List<PaperSummary>> centralPapers(@RequestParam String curriculum,
                                                         @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page) {
        return ApiResponse.success(service.centralPapers(curriculum, page), "Generated papers loaded");
    }

    @GetMapping("/exam-options")
    @PermissionRequired(VIEW)
    public ApiResponse<List<ExamOption>> exams(@ModelAttribute Scope scope) {
        return ApiResponse.success(service.exams(scope), "Examinations loaded");
    }

    @GetMapping("/objectives")
    @PermissionRequired(VIEW)
    public ApiResponse<List<Objective>> objectives(@ModelAttribute Scope scope) {
        return ApiResponse.success(service.objectives(scope), "Syllabus objectives loaded");
    }

    @PostMapping("/objectives")
    @PermissionRequired(SYLLABUS)
    public ApiResponse<Objective> objective(@Valid @RequestBody ObjectiveInput input) {
        return ApiResponse.success(service.createObjective(input), "Syllabus objective saved");
    }

    @GetMapping("/questions")
    @PermissionRequired(VIEW)
    public ApiResponse<List<Question>> questions(@ModelAttribute Scope scope,
                                                 @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page,
                                                 @RequestParam(required = false) Bank bank,
                                                 @RequestParam(required = false) String status) {
        return ApiResponse.success(service.questions(scope, page, bank, status), "Question bank loaded");
    }

    @GetMapping("/questions/reviewable")
    @PermissionRequired(REVIEW)
    public ApiResponse<List<Long>> reviewableQuestions(@ModelAttribute Scope scope,
                                                        @RequestParam(required = false) Bank bank) {
        return ApiResponse.success(service.reviewableQuestions(scope, bank), "Reviewable drafts loaded");
    }

    @PostMapping("/questions/approve")
    @PermissionRequired(REVIEW)
    public ApiResponse<Integer> approveQuestions(@Valid @RequestBody QuestionApproval input) {
        return ApiResponse.success(service.approveQuestions(input), "Questions approved");
    }

    @PostMapping("/questions")
    @PermissionRequired(EDIT)
    public ApiResponse<Question> createQuestion(@Valid @RequestBody QuestionInput input) {
        return ApiResponse.success(service.createQuestion(input), "Question draft saved");
    }

    @PutMapping("/questions/{id}")
    @PermissionRequired(EDIT)
    public ApiResponse<Question> updateQuestion(@PathVariable long id, @Valid @RequestBody QuestionInput input) {
        return ApiResponse.success(service.updateQuestion(id, input), "Question draft updated");
    }

    @PostMapping("/questions/{id}/review")
    @PermissionRequired(REVIEW)
    public ApiResponse<Question> reviewQuestion(@PathVariable long id, @RequestParam boolean approve) {
        return ApiResponse.success(service.reviewQuestion(id, approve), approve ? "Question approved" : "Question retired");
    }

    @GetMapping("/questions/{id}/usage")
    @PermissionRequired(VIEW)
    public ApiResponse<List<History>> history(@PathVariable long id, @ModelAttribute Scope scope) {
        return ApiResponse.success(service.history(scope, id), "Question usage loaded");
    }

    @GetMapping
    @PermissionRequired(VIEW)
    public ApiResponse<List<PaperSummary>> papers(@ModelAttribute Scope scope,
                                                 @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page) {
        return ApiResponse.success(service.papers(scope, page), "Paper editions loaded");
    }

    @PostMapping
    @PermissionRequired(EDIT)
    public ApiResponse<Result> generate(@Valid @RequestBody Blueprint blueprint) {
        return ApiResponse.success(service.generate(blueprint), "Paper optimization completed");
    }

    @GetMapping("/{id}")
    @PermissionRequired(VIEW)
    public ApiResponse<Paper> paper(@PathVariable long id) {
        return ApiResponse.success(service.paper(id), "Paper loaded");
    }

    @PostMapping("/{id}/regenerate")
    @PermissionRequired(EDIT)
    public ApiResponse<Result> regenerate(@PathVariable long id, @RequestParam int seed) {
        return ApiResponse.success(service.regenerate(id, seed), "Paper optimization completed");
    }

    @PostMapping("/{id}/replace")
    @PermissionRequired(EDIT)
    public ApiResponse<Paper> replace(@PathVariable long id, @RequestParam int set, @RequestParam int number) {
        return ApiResponse.success(service.replace(id, set, number), "Question replaced");
    }

    @PostMapping("/{id}/approve")
    @PermissionRequired(REVIEW)
    public ApiResponse<Paper> approve(@PathVariable long id) {
        return ApiResponse.success(service.approve(id), "Paper approved");
    }

    @DeleteMapping("/{id}")
    @PermissionRequired(EDIT)
    public ApiResponse<Void> delete(@PathVariable long id) {
        service.deletePaper(id);
        return ApiResponse.success(null, "Paper deleted");
    }

    @PostMapping("/ai-draft")
    @PermissionRequired(EDIT)
    public ApiResponse<Question> ai(@Valid @RequestBody Fallback input) {
        return ApiResponse.success(service.fallback(input), "AI draft saved for teacher review");
    }

    @GetMapping(value = "/{id}/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    @PermissionRequired(VIEW)
    public ResponseEntity<byte[]> pdf(@PathVariable long id, @RequestParam int set,
                                      @RequestParam(defaultValue = "false") boolean key) {
        var paper = service.paper(id);
        String filename = "paper-" + id + "-set-" + set + (key ? "-marking-scheme.pdf" : ".pdf");
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
                .body(pdf.render(paper, set, key));
    }
}
