package com.school.erp.exception;

import com.school.erp.api.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.InvalidDataAccessResourceUsageException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.HttpMessageNotWritableException;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GlobalExceptionHandlerTest {

    private GlobalExceptionHandler handler;

    @Mock
    private HttpServletRequest request;

    @BeforeEach
    void setUp() {
        handler = new GlobalExceptionHandler();
    }

    @Test
    void handleMethodArgumentTypeMismatch_shouldReturnBadRequestWithClearMessage() {
        MethodArgumentTypeMismatchException exception = new MethodArgumentTypeMismatchException(
                "undefined",
                Long.class,
                "schoolId",
                null,
                new NumberFormatException("For input string: \"undefined\"")
        );

        when(request.getMethod()).thenReturn("GET");
        when(request.getRequestURI()).thenReturn("/api/v1/students");

        ResponseEntity<ApiResponse<Void>> response = handler.handleMethodArgumentTypeMismatch(exception, request);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertNotNull(response.getBody());
        assertTrue(response.getBody().message().contains("schoolId"));
        assertTrue(response.getBody().message().contains("undefined"));
    }

    @Test
    void handleHttpMessageNotReadable_shouldReturnBadRequest() {
        HttpMessageNotReadableException exception = new HttpMessageNotReadableException("Malformed JSON", (org.springframework.http.HttpInputMessage) null);

        when(request.getMethod()).thenReturn("POST");
        when(request.getRequestURI()).thenReturn("/api/v1/students");

        ResponseEntity<ApiResponse<Void>> response = handler.handleHttpMessageNotReadable(exception, request);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals("Malformed or unreadable request body", response.getBody().message());
    }

    @Test
    void handleGeneric_shouldReturnInternalServerError() {
        RuntimeException exception = new RuntimeException("Something failed");

        when(request.getMethod()).thenReturn("GET");
        when(request.getRequestURI()).thenReturn("/api/v1/test");

        ResponseEntity<ApiResponse<Void>> response = handler.handleGeneric(exception, request);

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertNotNull(response.getBody());
        // Internal exception details must never leak to clients
        assertEquals("An unexpected server error occurred. Please try again later.", response.getBody().message());
    }

    @Test
    void handleGeneric_shouldSuppressBodyForSseRequest() {
        RuntimeException exception = new RuntimeException("Broken pipe");
        when(request.getHeader(HttpHeaders.ACCEPT)).thenReturn(MediaType.TEXT_EVENT_STREAM_VALUE);
        when(request.getMethod()).thenReturn("GET");
        when(request.getRequestURI()).thenReturn("/api/notifications/stream");

        ResponseEntity<ApiResponse<Void>> response = handler.handleGeneric(exception, request);

        assertNull(response);
    }

    @Test
    void handleHttpMessageNotWritable_shouldSuppressBodyForSseRequest() {
        HttpMessageNotWritableException exception = new HttpMessageNotWritableException(
                "No converter for [class com.school.erp.api.ApiResponse] with preset Content-Type 'text/event-stream'"
        );
        when(request.getHeader(HttpHeaders.ACCEPT)).thenReturn(MediaType.TEXT_EVENT_STREAM_VALUE);
        when(request.getMethod()).thenReturn("GET");
        when(request.getRequestURI()).thenReturn("/api/notifications/stream");

        ResponseEntity<ApiResponse<Void>> response = handler.handleHttpMessageNotWritable(exception, request);

        assertNull(response);
    }

    @Test
    void handleHttpMessageNotWritable_shouldReturnInternalServerErrorForJsonRequest() {
        HttpMessageNotWritableException exception = new HttpMessageNotWritableException("Serialization failed");
        when(request.getMethod()).thenReturn("GET");
        when(request.getRequestURI()).thenReturn("/api/v1/test");

        ResponseEntity<ApiResponse<Void>> response = handler.handleHttpMessageNotWritable(exception, request);

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertNotNull(response.getBody());
    }

    @Test
    void handleAsyncRequestNotUsable_shouldNotThrow() {
        AsyncRequestNotUsableException exception = new AsyncRequestNotUsableException("Client disconnected");
        when(request.getMethod()).thenReturn("GET");
        when(request.getRequestURI()).thenReturn("/api/notifications/stream");

        handler.handleAsyncRequestNotUsable(exception, request);
    }

    @Test
    void handleDataAccess_shouldSanitizeRawSqlExceptions() {
        InvalidDataAccessResourceUsageException exception = new InvalidDataAccessResourceUsageException(
                "JDBC exception executing SQL [ERROR: function lower(bytea) does not exist] [select cn1_0.id from cms_notices cn1_0]"
        );

        when(request.getMethod()).thenReturn("GET");
        when(request.getRequestURI()).thenReturn("/api/v1/cms/notices");

        ResponseEntity<ApiResponse<Void>> response = handler.handleDataAccess(exception, request);

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals("A database error occurred while processing your request.", response.getBody().message());
    }
}
