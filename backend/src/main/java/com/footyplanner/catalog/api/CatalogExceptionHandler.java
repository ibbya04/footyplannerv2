package com.footyplanner.catalog.api;

import com.footyplanner.catalog.domain.FixtureNotFoundException;
import com.footyplanner.catalog.domain.InvalidFixtureQueryException;
import java.net.URI;
import java.util.List;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = CatalogController.class)
public class CatalogExceptionHandler {

    static final URI INVALID_QUERY_TYPE = URI.create("urn:footyplanner:problem:invalid-query");
    static final URI FIXTURE_NOT_FOUND_TYPE = URI.create("urn:footyplanner:problem:fixture-not-found");

    public record FieldErrorDetail(String field, String message) {}

    @ExceptionHandler(InvalidFixtureQueryException.class)
    public ProblemDetail handleInvalidFixtureQuery(InvalidFixtureQueryException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
        problem.setType(INVALID_QUERY_TYPE);
        problem.setTitle("Invalid fixture query");
        List<FieldErrorDetail> errors = ex.violations().stream()
                .map(v -> new FieldErrorDetail(v.field(), v.message()))
                .toList();
        problem.setProperty("errors", errors);
        return problem;
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        String field = ex.getName();
        String expected = describeExpectedType(ex.getRequiredType());
        String detail = "Invalid value for parameter '" + field + "': expected " + expected;

        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detail);
        problem.setType(INVALID_QUERY_TYPE);
        problem.setTitle("Invalid query parameter");
        problem.setProperty("errors", List.of(new FieldErrorDetail(field, "expected " + expected)));
        return problem;
    }

    @ExceptionHandler(FixtureNotFoundException.class)
    public ProblemDetail handleFixtureNotFound(FixtureNotFoundException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        problem.setType(FIXTURE_NOT_FOUND_TYPE);
        problem.setTitle("Fixture not found");
        return problem;
    }

    private static String describeExpectedType(Class<?> requiredType) {
        if (requiredType == null) {
            return "a valid value";
        }
        if (requiredType.getSimpleName().equals("LocalDate")) {
            return "an ISO date (YYYY-MM-DD)";
        }
        if (requiredType == Double.class
                || requiredType == double.class
                || requiredType == Float.class
                || requiredType == float.class) {
            return "a number";
        }
        if (Number.class.isAssignableFrom(requiredType) || requiredType.isPrimitive()) {
            return "an integer";
        }
        return "a valid " + requiredType.getSimpleName();
    }
}
