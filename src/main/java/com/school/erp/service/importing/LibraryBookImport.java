package com.school.erp.service.importing;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.school.erp.service.importing.ImportReview.*;

@Component
@RequiredArgsConstructor
class LibraryBookImport {
    static final List<String> HEADERS = List.of(
            "book_number", "isbn", "title", "author", "publisher",
            "category", "rack_location", "quantity", "available_copies",
            "price", "edition", "description", "cover_image_url"
    );

    private final JdbcTemplate jdbc;

    private record ExistingBook(
            long id,
            String bookNumber,
            String isbn,
            String title,
            String author,
            String publisher,
            String category,
            String rackLocation,
            int quantity,
            int availableCopies,
            BigDecimal price,
            String edition,
            String description,
            String coverImageUrl
    ) {}

    private record BookInsert(
            String bookNumber,
            String isbn,
            String title,
            String author,
            String publisher,
            String category,
            String rackLocation,
            int quantity,
            int availableCopies,
            BigDecimal price,
            String edition,
            String description,
            String coverImageUrl,
            String status
    ) {}

    SchoolImportService.Plan books(long schoolId, List<Map<String, String>> rows, String digest) {
        var existingByNumber = new HashMap<String, ExistingBook>();
        var existingByIsbn = new HashMap<String, ExistingBook>();
        var existingByTitleAuthor = new HashMap<String, ExistingBook>();

        jdbc.query("""
                SELECT id, book_number, isbn, title, author, publisher, category,
                       rack_location, quantity, available_copies, price, edition,
                       description, cover_image_url
                FROM library_books
                WHERE school_id = ?
                """, rs -> {
            var item = new ExistingBook(
                    rs.getLong("id"),
                    rs.getString("book_number"),
                    rs.getString("isbn"),
                    rs.getString("title"),
                    rs.getString("author"),
                    rs.getString("publisher"),
                    rs.getString("category"),
                    rs.getString("rack_location"),
                    rs.getInt("quantity"),
                    rs.getInt("available_copies"),
                    rs.getBigDecimal("price"),
                    rs.getString("edition"),
                    rs.getString("description"),
                    rs.getString("cover_image_url")
            );
            if (item.bookNumber() != null && !item.bookNumber().isBlank()) {
                existingByNumber.put(key(item.bookNumber()), item);
            }
            if (item.isbn() != null && !item.isbn().isBlank()) {
                existingByIsbn.put(key(item.isbn()), item);
            }
            existingByTitleAuthor.putIfAbsent(titleAuthorKey(item.title(), item.author()), item);
        }, schoolId);

        var report = new ImportReview(digest);
        var seenNumbers = new HashSet<String>();
        var seenIsbns = new HashSet<String>();
        var seenTitleAuthor = new HashSet<String>();
        var inserts = new ArrayList<BookInsert>();

        for (var row : rows) {
            try {
                String bookNumber = field(row, "book_number", 100, false);
                if (!bookNumber.isEmpty() && !seenNumbers.add(key(bookNumber))) {
                    throw new Invalid("book_number", "Book number is repeated in the file.");
                }

                String isbn = field(row, "isbn", 100, false);
                if (!isbn.isEmpty() && !seenIsbns.add(key(isbn))) {
                    throw new Invalid("isbn", "ISBN is repeated in the file.");
                }

                String title = field(row, "title", 255, true);
                String author = field(row, "author", 255, true);
                String publisher = field(row, "publisher", 255, false);
                String category = field(row, "category", 100, false);
                String rackLocation = field(row, "rack_location", 100, false);

                Integer quantity = number(row, "quantity", 0);
                if (quantity == null) {
                    quantity = 1;
                }
                Integer availableCopies = number(row, "available_copies", 0);
                if (availableCopies == null) {
                    availableCopies = quantity;
                }
                if (availableCopies > quantity) {
                    throw new Invalid("available_copies", "Available copies cannot exceed total quantity.");
                }

                BigDecimal price = parsePrice(row);
                String edition = field(row, "edition", 100, false);
                String description = field(row, "description", 1_000, false);
                String coverImageUrl = field(row, "cover_image_url", 500, false);
                if (!coverImageUrl.isEmpty() && !coverImageUrl.startsWith("http://") && !coverImageUrl.startsWith("https://")) {
                    throw new Invalid("cover_image_url", "Enter a valid HTTP or HTTPS image URL.");
                }

                String status = computeStatus(availableCopies);
                var resolution = Arrays.asList(bookNumber, isbn, title, author, publisher, category,
                        rackLocation, quantity, availableCopies, price, edition, status);

                ExistingBook matched = null;
                String conflictField = null;
                if (!bookNumber.isEmpty()) {
                    matched = existingByNumber.get(key(bookNumber));
                    conflictField = "book_number";
                } else if (!isbn.isEmpty()) {
                    matched = existingByIsbn.get(key(isbn));
                    conflictField = "isbn";
                } else {
                    String taKey = titleAuthorKey(title, author);
                    if (!seenTitleAuthor.add(taKey)) {
                        throw new Invalid("title", "Book title and author are repeated in the file.");
                    }
                    matched = existingByTitleAuthor.get(taKey);
                    conflictField = "title";
                }

                if (matched != null) {
                    if (!matchesExisting(matched, title, author, isbn, quantity)) {
                        throw new Invalid(conflictField, "Existing book conflicts with the uploaded details.");
                    }
                    report.match(row, "Book already exists in the catalog.", matched.id());
                    continue;
                }

                inserts.add(new BookInsert(
                        bookNumber, isbn, title, author, publisher, category, rackLocation,
                        quantity, availableCopies, price, edition, description, coverImageUrl, status
                ));
                report.create(row, "Create library book (" + status + ").", resolution, "libraryBooks");
            } catch (Invalid error) {
                report.block(row, error);
            }
        }

        return report.build(() -> applyBooks(schoolId, inserts));
    }

    private boolean matchesExisting(ExistingBook existing, String title, String author, String isbn, int quantity) {
        return Objects.equals(key(title), key(blank(existing.title())))
                && Objects.equals(key(author), key(blank(existing.author())))
                && optional(isbn, existing.isbn())
                && quantity == existing.quantity();
    }

    private void applyBooks(long schoolId, List<BookInsert> inserts) {
        if (inserts.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("""
                INSERT INTO library_books (
                    school_id, book_number, isbn, title, author, publisher,
                    category, rack_location, quantity, available_copies,
                    price, edition, description, cover_image_url, status
                ) VALUES (
                    ?, NULLIF(?, ''), NULLIF(?, ''), ?, ?, NULLIF(?, ''),
                    NULLIF(?, ''), NULLIF(?, ''), ?, ?,
                    ?, NULLIF(?, ''), NULLIF(?, ''), NULLIF(?, ''), ?
                )
                """, inserts, 200, (ps, item) -> {
            ps.setLong(1, schoolId);
            ps.setString(2, item.bookNumber());
            ps.setString(3, item.isbn());
            ps.setString(4, item.title());
            ps.setString(5, item.author());
            ps.setString(6, item.publisher());
            ps.setString(7, item.category());
            ps.setString(8, item.rackLocation());
            ps.setInt(9, item.quantity());
            ps.setInt(10, item.availableCopies());
            ps.setBigDecimal(11, item.price());
            ps.setString(12, item.edition());
            ps.setString(13, item.description());
            ps.setString(14, item.coverImageUrl());
            ps.setString(15, item.status());
        });
    }

    static BigDecimal parsePrice(Map<String, String> row) {
        String value = field(row, "price", 32, false);
        if (value.isEmpty()) {
            return null;
        }
        try {
            BigDecimal amount = new BigDecimal(value);
            if (amount.compareTo(BigDecimal.ZERO) < 0) {
                throw new Invalid("price", "Price cannot be negative.");
            }
            if (amount.scale() > 2) {
                throw new Invalid("price", "Price can have at most 2 decimal places.");
            }
            if (amount.compareTo(new BigDecimal("99999999.99")) > 0) {
                throw new Invalid("price", "Price exceeds the maximum allowed amount.");
            }
            return amount;
        } catch (NumberFormatException ex) {
            throw new Invalid("price", "Enter a valid numeric price.");
        }
    }

    static String computeStatus(int availableCopies) {
        if (availableCopies <= 0) return "OUT OF STOCK";
        if (availableCopies <= 2) return "LOW STOCK";
        return "IN STOCK";
    }

    private static String titleAuthorKey(String title, String author) {
        return key(blank(title)) + "|" + key(blank(author));
    }
}
