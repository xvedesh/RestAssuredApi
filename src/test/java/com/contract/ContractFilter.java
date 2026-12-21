package com.contract;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.model.Request;
import com.atlassian.oai.validator.report.ValidationReport;
import com.atlassian.oai.validator.restassured.RestAssuredRequest;
import com.atlassian.oai.validator.restassured.RestAssuredResponse;
import io.restassured.filter.Filter;
import io.restassured.filter.FilterContext;
import io.restassured.response.Response;
import io.restassured.specification.FilterableRequestSpecification;
import io.restassured.specification.FilterableResponseSpecification;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * RestAssured filter that validates every interaction against contract/openapi.yaml (Atlassian
 * swagger-request-validator) and records operation coverage.
 *
 * <p>{@code validateRequest=false} is used only for deliberately invalid requests (missing/expired/forged
 * tokens): their response is still validated (the 403 must match the documented error schema), but the
 * request itself is allowed to break the security requirement.</p>
 *
 * <p>Disable with {@code -Dcontract.validate=false} (e.g. to reproduce the Task 1 suite without the contract).</p>
 */
public final class ContractFilter implements Filter {

    private static volatile OpenApiInteractionValidator validator;

    /** What is validated and what is recorded in the run report (target/contract/). */
    private enum Mode {
        IN_CONTRACT(true, true, true),
        DELIBERATELY_INVALID_REQUEST(false, true, true),
        CLEANUP(true, false, true),
        SELF_CHECK(true, false, false);

        final boolean validateRequest;
        final boolean countsTowardCoverage;
        final boolean reportsViolations;

        Mode(boolean validateRequest, boolean countsTowardCoverage, boolean reportsViolations) {
            this.validateRequest = validateRequest;
            this.countsTowardCoverage = countsTowardCoverage;
            this.reportsViolations = reportsViolations;
        }
    }

    private final Mode mode;

    private ContractFilter(Mode mode) {
        this.mode = mode;
    }

    public static boolean enabled() {
        return !"false".equalsIgnoreCase(System.getProperty("contract.validate", "true"));
    }

    public static ContractFilter forRequest(boolean requestInContract) {
        return new ContractFilter(requestInContract ? Mode.IN_CONTRACT : Mode.DELIBERATELY_INVALID_REQUEST);
    }

    /** Cleanup traffic (After hooks): still validated, but not counted as test coverage. */
    public static ContractFilter forCleanup() {
        return new ContractFilter(Mode.CLEANUP);
    }

    /** Oracle self-check: a deliberately contract-breaking call must fail; kept out of coverage and the violation report. */
    public static ContractFilter forSelfCheck() {
        return new ContractFilter(Mode.SELF_CHECK);
    }

    /** Shared validator for contract/openapi.yaml (also used by the AI proposal gate for request bodies). */
    public static OpenApiInteractionValidator validator() {
        if (validator == null) {
            synchronized (ContractFilter.class) {
                if (validator == null) {
                    validator = OpenApiInteractionValidator
                            .createFor(SpecOperations.shared().specPath().toAbsolutePath().toString())
                            .build();
                }
            }
        }
        return validator;
    }

    @Override
    public Response filter(FilterableRequestSpecification requestSpec, FilterableResponseSpecification responseSpec,
                           FilterContext ctx) {
        Response response = ctx.next(requestSpec, responseSpec);
        String method = requestSpec.getMethod().toUpperCase(Locale.ROOT);
        String path = URI.create(requestSpec.getURI()).getPath();
        Optional<SpecOperations.SpecOperation> op = SpecOperations.shared().match(method, path);
        if (!op.isPresent()) {
            ContractReport.recordOutsideSpec(method + " " + path);
        } else if (mode.countsTowardCoverage) {
            ContractReport.recordInteraction(op.get().key(), response.getStatusCode());
        }

        Request request = RestAssuredRequest.of(requestSpec);
        ValidationReport report = mode.validateRequest
                ? validator().validate(request, RestAssuredResponse.of(response))
                : validator().validateResponse(path, Request.Method.valueOf(method), RestAssuredResponse.of(response));
        List<ValidationReport.Message> errors = report.getMessages().stream()
                .filter(m -> m.getLevel() == ValidationReport.Level.ERROR)
                .collect(Collectors.toList());
        if (!errors.isEmpty()) {
            ContractViolation violation = new ContractViolation(mode == Mode.CLEANUP ? "cleanup" : "test",
                    method, path, op.orElse(null), response.getStatusCode(),
                    errors, request.getBody().orElse(null), response.getBody().asString());
            if (mode.reportsViolations) {
                ContractReport.recordViolation(violation);
            }
            throw new AssertionError(violation.describe());
        }
        return response;
    }
}
