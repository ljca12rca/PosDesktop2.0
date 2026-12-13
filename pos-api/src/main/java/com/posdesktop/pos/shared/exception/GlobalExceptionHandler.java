package com.posdesktop.pos.shared.exception;

import com.posdesktop.pos.auth.exception.ForbiddenException;
import com.posdesktop.pos.auth.exception.UnauthorizedException;
import com.posdesktop.pos.shared.api.ApiErrorResponse;
import com.posdesktop.pos.facturacion.electronica.infraestructura.dataico.DataicoApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import com.mongodb.MongoException;
import com.mongodb.MongoSecurityException;
import com.mongodb.MongoTimeoutException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleValidation(
            MethodArgumentNotValidException exception,
            HttpServletRequest request
    ) {
        List<String> details = exception.getBindingResult()
                .getFieldErrors()
                .stream()
                .map(this::formatFieldError)
                .toList();

        return ResponseEntity.badRequest().body(
                ApiErrorResponse.of("La solicitud contiene datos invalidos.", request.getRequestURI(), details)
        );
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiErrorResponse> handleConstraintViolation(
            ConstraintViolationException exception,
            HttpServletRequest request
    ) {
        List<String> details = exception.getConstraintViolations()
                .stream()
                .map(violation -> violation.getPropertyPath() + ": " + violation.getMessage())
                .toList();

        return ResponseEntity.badRequest().body(
                ApiErrorResponse.of("La solicitud no cumple las restricciones requeridas.", request.getRequestURI(), details)
        );
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNotFound(
            ResourceNotFoundException exception,
            HttpServletRequest request
    ) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(
                ApiErrorResponse.of(exception.getMessage(), request.getRequestURI(), List.of())
        );
    }

    @ExceptionHandler(FeaturePendingException.class)
    public ResponseEntity<ApiErrorResponse> handlePendingFeature(
            FeaturePendingException exception,
            HttpServletRequest request
    ) {
        return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED).body(
                ApiErrorResponse.of(exception.getMessage(), request.getRequestURI(), List.of("Modulo inicial listo para implementar logica."))
        );
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiErrorResponse> handleIllegalArgument(
            IllegalArgumentException exception,
            HttpServletRequest request
    ) {
        return ResponseEntity.badRequest().body(
                ApiErrorResponse.of(exception.getMessage(), request.getRequestURI(), List.of())
        );
    }

    @ExceptionHandler(UnauthorizedException.class)
    public ResponseEntity<ApiErrorResponse> handleUnauthorized(
            UnauthorizedException exception,
            HttpServletRequest request
    ) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(
                ApiErrorResponse.of(exception.getMessage(), request.getRequestURI(), List.of())
        );
    }

    @ExceptionHandler(ForbiddenException.class)
    public ResponseEntity<ApiErrorResponse> handleForbidden(
            ForbiddenException exception,
            HttpServletRequest request
    ) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(
                ApiErrorResponse.of(exception.getMessage(), request.getRequestURI(), List.of())
        );
    }

    @ExceptionHandler(DataicoApiException.class)
    public ResponseEntity<ApiErrorResponse> handleDataico(
            DataicoApiException exception,
            HttpServletRequest request
    ) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(
                ApiErrorResponse.of(exception.getMessage(), request.getRequestURI(), List.of())
        );
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnhandled(
            Exception exception,
            HttpServletRequest request
    ) {
        boolean mongo = false;
        boolean authentication = false;
        boolean permissions = false;
        boolean unavailable = false;
        java.util.Set<Throwable> visited = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (Throwable cause = exception; cause != null && visited.add(cause); cause = cause.getCause()) {
            if (cause instanceof MongoException failure) {
                mongo = true;
                authentication |= cause instanceof MongoSecurityException || failure.getCode() == 18;
                permissions |= failure.getCode() == 13;
                unavailable |= cause instanceof MongoTimeoutException;
            }
        }
        if (mongo) {
            log.error("Fallo de MongoDB al atender {}", request.getRequestURI(), exception);
            String message = authentication
                    ? "No se pudo autenticar en MongoDB. Revisa usuario, contraseña y authentication-database en la configuración de la API."
                    : permissions
                    ? "El usuario de MongoDB no tiene permisos para consultar o guardar los soportes de facturas."
                    : unavailable
                    ? "MongoDB no está disponible. Revisa que esté iniciado y que el host y puerto sean correctos."
                    : "No se pudo acceder a los soportes de facturas en MongoDB. Consulta el registro de la API para conocer la causa.";
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(
                    ApiErrorResponse.of(message, request.getRequestURI(), List.of(message))
            );
        }
        log.error("Error inesperado al atender {}", request.getRequestURI(), exception);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(
                ApiErrorResponse.of(
                        "Ocurrio un error inesperado en la API.",
                        request.getRequestURI(),
                        List.of(exception.getClass().getSimpleName())
                )
        );
    }

    private String formatFieldError(FieldError error) {
        return error.getField() + ": " + error.getDefaultMessage();
    }
}
