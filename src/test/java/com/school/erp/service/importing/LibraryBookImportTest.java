package com.school.erp.service.importing;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LibraryBookImportTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final LibraryBookImport importer = new LibraryBookImport(jdbc);

    private Map<String, String> row(long num, Map<String, String> values) {
        var map = new LinkedHashMap<String, String>();
        for (String h : LibraryBookImport.HEADERS) {
            map.put(h, "");
        }
        map.putAll(values);
        map.put("_row", Long.toString(num));
        return map;
    }

    @Test
    void createsBooksAndComputesStockStatuses() {
        doNothing().when(jdbc).query(anyString(), any(RowCallbackHandler.class), anyLong());

        var rows = List.of(
                row(1, Map.of("title", "Pride and Prejudice", "author", "Jane Austen", "quantity", "10", "price", "399.00")),
                row(2, Map.of("title", "Atomic Habits", "author", "James Clear", "quantity", "5", "available_copies", "2")),
                row(3, Map.of("title", "Clean Code", "author", "Robert Martin", "quantity", "3", "available_copies", "0"))
        );

        var plan = importer.books(1L, rows, "digest-1");
        assertEquals(3, plan.preview().creates());
        assertEquals(0, plan.preview().blocked());
        assertEquals(3, plan.preview().recordsToCreate().get("libraryBooks"));
        assertTrue(plan.results().get(0).message().contains("IN STOCK"));
        assertTrue(plan.results().get(1).message().contains("LOW STOCK"));
        assertTrue(plan.results().get(2).message().contains("OUT OF STOCK"));
    }

    @Test
    void blocksAvailableCopiesExceedingQuantityAndInvalidPrice() {
        doNothing().when(jdbc).query(anyString(), any(RowCallbackHandler.class), anyLong());

        var rows = List.of(
                row(1, Map.of("title", "Book A", "author", "Author A", "quantity", "2", "available_copies", "5")),
                row(2, Map.of("title", "Book B", "author", "Author B", "price", "12.345")),
                row(3, Map.of("title", "Book C", "author", "Author C", "price", "-10")),
                row(4, Map.of("title", "Book D", "author", "Author D", "cover_image_url", "ftp://bad-url"))
        );

        var plan = importer.books(1L, rows, "digest-2");
        assertEquals(0, plan.preview().creates());
        assertEquals(4, plan.preview().blocked());
        assertEquals("available_copies", plan.results().get(0).field());
        assertEquals("price", plan.results().get(1).field());
        assertEquals("price", plan.results().get(2).field());
        assertEquals("cover_image_url", plan.results().get(3).field());
    }

    @Test
    void blocksDuplicateIsbnInsideFile() {
        doNothing().when(jdbc).query(anyString(), any(RowCallbackHandler.class), anyLong());

        var rows = List.of(
                row(1, Map.of("isbn", "9780141439518", "title", "Book 1", "author", "Author 1")),
                row(2, Map.of("isbn", "9780141439518", "title", "Book 2", "author", "Author 2"))
        );

        var plan = importer.books(1L, rows, "digest-3");
        assertEquals(1, plan.preview().creates());
        assertEquals(1, plan.preview().blocked());
        assertEquals("isbn", plan.results().get(1).field());
    }
}
