package com.posdesktop.pos.shared.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.mongodb.MongoException;
import com.mongodb.MongoTimeoutException;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.UncategorizedMongoDbException;
import org.springframework.http.HttpStatus;

class GlobalExceptionHandlerMongoTest {
    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    private HttpServletRequest request() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn("/api/v1/facturas/123");
        return request;
    }

    @Test
    void wrappedAuthenticationFailureExplainsConfigurationWithoutExposingCause() {
        var error = new UncategorizedMongoDbException("internal", new MongoException(18, "private-driver-details"));
        var response = handler.handleUnhandled(error, request());
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody().message()).contains("autenticar", "authentication-database");
        assertThat(response.getBody().details()).containsExactly(response.getBody().message());
        assertThat(response.getBody().toString()).doesNotContain("private-driver-details", "UncategorizedMongoDbException");
    }

    @Test
    void missingPermissionsAndServerTimeoutHaveDifferentMessages() {
        var denied = handler.handleUnhandled(new UncategorizedMongoDbException("internal", new MongoException(13, "denied")), request());
        assertThat(denied.getBody().message()).contains("permisos");
        var timeout = handler.handleUnhandled(new UncategorizedMongoDbException("internal", new MongoTimeoutException("timeout")), request());
        assertThat(timeout.getBody().message()).contains("host y puerto");
    }

    @Test
    void unrelatedFailureKeepsInternalServerError() {
        var response = handler.handleUnhandled(new IllegalStateException("other"), request());
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    }
}
