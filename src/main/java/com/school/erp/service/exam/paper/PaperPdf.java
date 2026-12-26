package com.school.erp.service.exam.paper;

import com.school.erp.dto.exam.paper.PaperModels.*;
import com.school.erp.exception.BadRequestException;
import com.school.erp.exception.ConflictException;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Component
public class PaperPdf {
    private final String fontPath;

    public PaperPdf(@Value("${schooly.papers.pdf-font:${SCHOOLY_PAPER_PDF_FONT:}}") String fontPath) {
        this.fontPath = fontPath;
    }

    public byte[] render(Paper paper, int set, boolean key) {
        if (!"APPROVED".equals(paper.status())) throw new ConflictException("Approve this paper before exporting it.");
        var snapshot = paper.snapshot();
        if (set < 1 || set > snapshot.sets().size()) throw new BadRequestException("Select a valid set.");
        var blueprint = snapshot.blueprint();
        String edition = "Set " + (char) ('A' + set - 1);
        String label = key ? "Marking Scheme" : "Question Paper";
        String footerLeft = snapshot.schoolName() + " · " + edition + (key ? " · Marking Scheme" : "");

        try (var document = new PDDocument(); var output = new ByteArrayOutputStream()) {
            document.getDocumentInformation().setTitle(blueprint.title() + " - " + edition + " - " + label);
            var regularFont = loadFont(document, false);
            var boldFont = loadFont(document, true);

            try (var page = new Layout(document, regularFont, boldFont)) {
                // Header block matching the formal school examination template
                page.centered(snapshot.schoolName(), boldFont, 16, 4);
                page.centered(blueprint.title(), boldFont, 12, 3);
                page.centered("Class – " + snapshot.className(), boldFont, 11, 2);
                page.centered("Subject – " + snapshot.subjectName(), boldFont, 11, 2);
                String metaSubtitle = (snapshot.yearName() != null && !snapshot.yearName().isBlank() ? snapshot.yearName() + " · " : "")
                        + edition + (key ? " · Marking Scheme" : "");
                page.centered(metaSubtitle, regularFont, 9, 8);

                // Solid border + Time / M.M. row
                page.solidRule(0.9f);
                page.metaRow("Time – " + formatDuration(blueprint.minutes()), "M.M. - " + blueprint.total());
                page.solidRule(0.9f);
                page.gap(6);

                // Instructions
                boolean hasChoices = snapshot.sets().get(set - 1).stream().anyMatch(slot -> slot.questions().size() > 1);
                if (!key && blueprint.instructions() != null && !blueprint.instructions().isBlank()) {
                    page.fullText(blueprint.instructions(), regularFont, 10);
                    page.gap(4);
                }
                if (hasChoices) {
                    page.fullText("For questions marked OR, attempt one alternative only.", regularFont, 9.5f);
                    page.gap(6);
                }

                // Sections grouped by question type
                Type previousType = null;
                int number = 0;
                for (Slot slot : snapshot.sets().get(set - 1)) {
                    var first = slot.first().content();
                    if (previousType != first.type()) {
                        previousType = first.type();
                        page.ensure(68);
                        page.gap(8);
                        page.centered(typeLabel(previousType), boldFont, 11.5f, 8);
                    }
                    number++;
                    page.ensure(40);
                    page.questionRow(number, first.marks(), slot.questions(), key);
                    page.gap(8);
                }

                page.close();
                page.stampFooters(footerLeft);
            }
            document.save(output);
            return output.toByteArray();
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("The PDF font does not cover a character in this paper. Configure a font that supports the syllabus language.");
        } catch (IOException e) {
            throw new IllegalStateException("Could not render examination PDF", e);
        }
    }

    private PDFont loadFont(PDDocument document, boolean bold) throws IOException {
        if (!fontPath.isBlank()) return PDType0Font.load(document, Path.of(fontPath).toFile());
        var candidates = bold
                ? List.of(
                        "/usr/share/fonts/truetype/dejavu/DejaVuSerif-Bold.ttf",
                        "/System/Library/Fonts/Supplemental/Times New Roman Bold.ttf",
                        "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
                        "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
                        "/System/Library/Fonts/Supplemental/Arial Unicode.ttf")
                : List.of(
                        "/usr/share/fonts/truetype/dejavu/DejaVuSerif.ttf",
                        "/System/Library/Fonts/Supplemental/Times New Roman.ttf",
                        "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
                        "/System/Library/Fonts/Supplemental/Arial Unicode.ttf");
        for (String path : candidates) {
            if (Files.isReadable(Path.of(path))) return PDType0Font.load(document, Path.of(path).toFile());
        }
        return new PDType1Font(bold ? Standard14Fonts.FontName.TIMES_BOLD : Standard14Fonts.FontName.TIMES_ROMAN);
    }

    static String formatDuration(int minutes) {
        int hours = minutes / 60;
        int mins = minutes % 60;
        if (hours > 0 && mins > 0) return hours + " Hr " + mins + " Min";
        if (hours > 0) return hours + " Hr";
        return mins + " Min";
    }

    private static String typeLabel(Type type) {
        return switch (type) {
            case MCQ -> "MCQ";
            case SHORT_ANSWER -> "SHORT ANSWER";
            case LONG_ANSWER -> "LONG ANSWER";
            case TRUE_FALSE -> "TRUE / FALSE";
            case FILL_IN -> "FILL IN THE BLANK";
            case CASE_STUDY -> "CASE STUDY";
        };
    }

    private static class Layout implements AutoCloseable {
        private static final float PAGE_W = PDRectangle.A4.getWidth();
        private static final float PAGE_H = PDRectangle.A4.getHeight();
        private static final float LEFT = 46;
        private static final float RIGHT = PAGE_W - 46;
        private static final float WIDTH = RIGHT - LEFT;
        private static final float Q_NUM_W = 46;
        private static final float MARKS_W = 44;
        private static final float BODY_X = LEFT + Q_NUM_W;
        private static final float BODY_W = WIDTH - Q_NUM_W - MARKS_W;

        private final PDDocument document;
        private final PDFont regular;
        private final PDFont bold;
        private PDPageContentStream stream;
        private float y;

        Layout(PDDocument document, PDFont regular, PDFont bold) throws IOException {
            this.document = document;
            this.regular = regular;
            this.bold = bold;
            nextPage();
        }

        void centered(String text, PDFont font, float size, float spaceAfter) throws IOException {
            for (String line : wrap(text, font, size, WIDTH)) {
                ensure(size + 4);
                float x = LEFT + (WIDTH - width(line, font, size)) / 2f;
                draw(line, font, x, y, size);
                y -= size + 4;
            }
            y -= spaceAfter;
        }

        void metaRow(String leftText, String rightText) throws IOException {
            ensure(20);
            float size = 11f;
            float baseline = y - 3;
            draw(leftText, bold, LEFT, baseline, size);
            draw(rightText, bold, RIGHT - width(rightText, bold, size), baseline, size);
            y -= 14;
        }

        void solidRule(float lineWidth) throws IOException {
            ensure(8);
            stream.setStrokingColor(0.08f, 0.08f, 0.08f);
            stream.setLineWidth(lineWidth);
            segment(LEFT, y, RIGHT, y);
            stream.setLineWidth(0.5f);
            y -= 8;
        }

        void fullText(String value, PDFont font, float size) throws IOException {
            for (String paragraph : value.replace("\t", " ").split("\\R", -1)) {
                for (String line : wrap(paragraph, font, size, WIDTH)) {
                    ensure(size + 4);
                    draw(line, font, LEFT, y, size);
                    y -= size + 4;
                }
            }
        }

        void questionRow(int number, int marks, List<Question> questions, boolean key) throws IOException {
            String qLabel = "Q. " + number + " -";
            String marksLabel = "(" + marks + ")";
            float labelY = y;
            draw(qLabel, bold, LEFT, labelY, 10.5f);
            draw(marksLabel, regular, RIGHT - width(marksLabel, regular, 10.5f), labelY, 10.5f);

            for (int i = 0; i < questions.size(); i++) {
                var content = questions.get(i).content();
                if (i > 0) {
                    ensure(24);
                    gap(3);
                    float orX = BODY_X + (BODY_W - width("OR", bold, 10f)) / 2f;
                    draw("OR", bold, orX, y, 10f);
                    y -= 14;
                }
                bodyText(content.prompt(), regular, 10.5f, 0);
                if (content.graph() != null) graph(content.graph());
                if (!content.options().isEmpty()) {
                    gap(2);
                    for (int j = 0; j < content.options().size(); j++) {
                        var option = content.options().get(j);
                        String letter = String.valueOf((char) ('A' + j));
                        boolean markCorrect = key && option.correct();
                        String optLine = "Option (" + letter + ") " + option.text() + (markCorrect ? "  [Correct]" : "");
                        bodyText(optLine, markCorrect ? bold : regular, 10f, 4);
                        if (key && option.rationale() != null && !option.rationale().isBlank()) {
                            bodyText(option.rationale(), regular, 9f, 16);
                        }
                    }
                }
                if (key) {
                    gap(4);
                    bodyText("Answer: " + content.answer(), bold, 9.5f, 4);
                    for (Rubric criterion : content.rubric()) {
                        bodyText("[" + criterion.marks() + "] " + criterion.criterion(), regular, 9.5f, 8);
                    }
                }
            }
        }

        private void bodyText(String value, PDFont font, float size, float indent) throws IOException {
            float maxWidth = BODY_W - indent;
            float x = BODY_X + indent;
            for (String paragraph : value.replace("\t", " ").split("\\R", -1)) {
                for (String line : wrap(paragraph, font, size, maxWidth)) {
                    ensure(size + 4.5f);
                    draw(line, font, x, y, size);
                    y -= size + 4.5f;
                }
            }
        }

        private List<String> wrap(String text, PDFont font, float size, float maxWidth) throws IOException {
            var lines = new ArrayList<String>();
            var line = new StringBuilder();
            for (int code : text.codePoints().filter(c -> !Character.isISOControl(c)).toArray()) {
                line.appendCodePoint(code);
                if (width(line.toString(), font, size) <= maxWidth) continue;
                int breakAt = line.lastIndexOf(" ");
                if (breakAt <= 0) breakAt = line.length() - Character.charCount(code);
                if (breakAt <= 0) breakAt = line.length();
                lines.add(line.substring(0, breakAt).stripTrailing());
                line.delete(0, breakAt);
                if (!line.isEmpty() && line.charAt(0) == ' ') line.deleteCharAt(0);
            }
            lines.add(line.toString());
            return lines;
        }

        void graph(Graph graph) throws IOException {
            ensure(170);
            gap(8);
            float x = BODY_X + 38, bottom = y - 118, w = Math.min(BODY_W - 50, 290), h = 104;
            double minX = graph.points().stream().mapToDouble(Point::x).min().orElse(0);
            double maxX = graph.points().stream().mapToDouble(Point::x).max().orElse(1);
            double minY = graph.points().stream().mapToDouble(Point::y).min().orElse(0);
            double maxY = graph.points().stream().mapToDouble(Point::y).max().orElse(1);
            if (maxY == minY) { minY -= Math.max(1, Math.abs(minY) * .1); maxY += Math.max(1, Math.abs(maxY) * .1); }
            for (int tick = 0; tick <= 4; tick++) {
                float fraction = tick / 4f;
                float tickX = x + fraction * w, tickY = bottom + fraction * h;
                stream.setStrokingColor(.83f, .86f, .91f);
                segment(tickX, bottom, tickX, bottom + h);
                segment(x, tickY, x + w, tickY);
                draw(tick(minX + fraction * (maxX - minX)), regular, tickX - 7, bottom - 12, 7);
                draw(tick(minY + fraction * (maxY - minY)), regular, BODY_X + 2, tickY - 2, 7);
            }
            stream.setStrokingColor(.2f, .2f, .2f);
            segment(x, bottom, x + w, bottom);
            segment(x, bottom, x, bottom + h);
            if (minY < 0 && maxY > 0) {
                float zeroY = bottom + (float) (-minY / (maxY - minY)) * h;
                segment(x, zeroY, x + w, zeroY);
            }
            if (minX < 0 && maxX > 0) {
                float zeroX = x + (float) (-minX / (maxX - minX)) * w;
                segment(zeroX, bottom, zeroX, bottom + h);
            }
            stream.setStrokingColor(.1f, .25f, .5f);
            stream.setLineWidth(1.4f);
            boolean first = true;
            for (Point point : graph.points()) {
                float px = x + (float) ((point.x() - minX) / (maxX - minX)) * w;
                float py = bottom + (float) ((point.y() - minY) / (maxY - minY)) * h;
                if (first) stream.moveTo(px, py);
                else stream.lineTo(px, py);
                first = false;
            }
            stream.stroke();
            stream.setLineWidth(.5f);
            draw(graph.yLabel(), regular, x, bottom + h + 6, 8.5f);
            draw(graph.xLabel(), regular, x, bottom - 24, 8.5f);
            y = bottom - 34;
        }

        void gap(float size) { y -= size; }

        void ensure(float height) throws IOException {
            if (y - height < 54) nextPage();
        }

        private void nextPage() throws IOException {
            close();
            var page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            stream = new PDPageContentStream(document, page);
            stream.setNonStrokingColor(0.08f, 0.08f, 0.08f);
            y = PAGE_H - 48;
        }

        void stampFooters(String footerLeft) throws IOException {
            int total = document.getNumberOfPages();
            for (int i = 0; i < total; i++) {
                var page = document.getPage(i);
                try (var footer = new PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
                    footer.setStrokingColor(0.75f, 0.78f, 0.82f);
                    footer.setLineWidth(0.5f);
                    footer.moveTo(LEFT, 40);
                    footer.lineTo(RIGHT, 40);
                    footer.stroke();

                    footer.setNonStrokingColor(0.35f, 0.38f, 0.43f);
                    footer.beginText();
                    footer.setFont(regular, 8.5f);
                    footer.newLineAtOffset(LEFT, 27);
                    footer.showText(footerLeft);
                    footer.endText();

                    String count = (i + 1) + " / " + total;
                    footer.beginText();
                    footer.setFont(regular, 8.5f);
                    footer.newLineAtOffset(RIGHT - width(count, regular, 8.5f), 27);
                    footer.showText(count);
                    footer.endText();
                }
            }
        }

        private float width(String value, PDFont font, float size) throws IOException {
            return font.getStringWidth(value) * size / 1000f;
        }

        private void draw(String text, PDFont font, float x, float y, float size) throws IOException {
            stream.beginText();
            stream.setFont(font, size);
            stream.newLineAtOffset(x, y);
            stream.showText(text);
            stream.endText();
        }

        private void segment(float x1, float y1, float x2, float y2) throws IOException {
            stream.moveTo(x1, y1);
            stream.lineTo(x2, y2);
            stream.stroke();
        }

        private static String tick(double value) {
            return String.format(Locale.ROOT, "%.4g", value).replaceFirst("(\\.\\d*?[1-9])0+$|\\.0+$", "$1");
        }

        @Override
        public void close() throws IOException {
            if (stream != null) {
                stream.close();
                stream = null;
            }
        }
    }
}
