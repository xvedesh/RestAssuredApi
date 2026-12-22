package com.contract;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.parser.OpenAPIV3Parser;
import io.swagger.v3.parser.core.models.ParseOptions;
import io.swagger.v3.parser.core.models.SwaggerParseResult;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The operation allowlist of contract/openapi.yaml: (method, path template, operationId, documented statuses,
 * query parameters). Used to attribute every HTTP call to a spec operation (coverage report) and by the AI
 * proposal gate to reject proposals that target operations the spec does not define.
 */
public final class SpecOperations {

    public static final String DEFAULT_SPEC = "contract/openapi.yaml";
    private static final Pattern VARIABLE = Pattern.compile("\\{([^/}]+)}");

    private static volatile SpecOperations shared;

    private final Path specPath;
    private final OpenAPI api;
    private final List<SpecOperation> operations;

    public static final class SpecOperation {
        private final String method;
        private final String pathTemplate;
        private final String operationId;
        private final Set<String> documentedStatuses;
        private final Set<String> queryParameters;
        private final Set<String> pathVariables;
        private final boolean requiresAuth;
        private final boolean requestBodyRequired;
        private final Pattern pattern;

        SpecOperation(String method, String pathTemplate, String operationId, Set<String> documentedStatuses,
                      Set<String> queryParameters, boolean requiresAuth, boolean requestBodyRequired) {
            this.method = method;
            this.pathTemplate = pathTemplate;
            this.operationId = operationId;
            this.documentedStatuses = Collections.unmodifiableSet(documentedStatuses);
            this.queryParameters = Collections.unmodifiableSet(queryParameters);
            Set<String> vars = new LinkedHashSet<>();
            Matcher m = VARIABLE.matcher(pathTemplate);
            while (m.find()) {
                vars.add(m.group(1));
            }
            this.pathVariables = Collections.unmodifiableSet(vars);
            this.requiresAuth = requiresAuth;
            this.requestBodyRequired = requestBodyRequired;
            this.pattern = Pattern.compile("^" + pathTemplate.replaceAll("\\{[^/}]+}", "[^/]+") + "/?$");
        }

        public String method() { return method; }

        public String pathTemplate() { return pathTemplate; }

        public String operationId() { return operationId; }

        public Set<String> documentedStatuses() { return documentedStatuses; }

        public Set<String> queryParameters() { return queryParameters; }

        /** Variables of the path template, e.g. [id] for /accounts/{id}. */
        public Set<String> pathVariables() { return pathVariables; }

        /** True when the operation (or the global default) has a security requirement. */
        public boolean requiresAuth() { return requiresAuth; }

        public boolean requestBodyRequired() { return requestBodyRequired; }

        public String key() { return method + " " + pathTemplate; }

        boolean isTemplated() { return pathTemplate.contains("{"); }

        boolean matches(String concretePath) { return pattern.matcher(concretePath).matches(); }
    }

    private SpecOperations(Path specPath) {
        if (!Files.isRegularFile(specPath)) {
            throw new IllegalStateException("OpenAPI contract not found: " + specPath.toAbsolutePath());
        }
        this.specPath = specPath;
        ParseOptions options = new ParseOptions();
        options.setResolve(true);
        options.setResolveFully(true); // inline $ref parameters so their name/in are available
        SwaggerParseResult result = new OpenAPIV3Parser().readLocation(specPath.toAbsolutePath().toString(), null, options);
        if (result.getOpenAPI() == null || (result.getMessages() != null && !result.getMessages().isEmpty())) {
            throw new IllegalStateException("Invalid OpenAPI contract " + specPath + ": " + result.getMessages());
        }
        this.api = result.getOpenAPI();
        List<SpecOperation> ops = new ArrayList<>();
        for (Map.Entry<String, PathItem> entry : api.getPaths().entrySet()) {
            PathItem item = entry.getValue();
            for (Map.Entry<PathItem.HttpMethod, Operation> op : item.readOperationsMap().entrySet()) {
                Set<String> query = new LinkedHashSet<>();
                List<Parameter> params = new ArrayList<>();
                if (item.getParameters() != null) {
                    params.addAll(item.getParameters());
                }
                if (op.getValue().getParameters() != null) {
                    params.addAll(op.getValue().getParameters());
                }
                for (Parameter p : params) {
                    if ("query".equals(p.getIn())) {
                        query.add(p.getName());
                    }
                }
                List<?> security = op.getValue().getSecurity() != null ? op.getValue().getSecurity() : api.getSecurity();
                boolean bodyRequired = op.getValue().getRequestBody() != null
                        && Boolean.TRUE.equals(op.getValue().getRequestBody().getRequired());
                ops.add(new SpecOperation(op.getKey().name(), entry.getKey(), op.getValue().getOperationId(),
                        new TreeSet<>(op.getValue().getResponses().keySet()), query,
                        security != null && !security.isEmpty(), bodyRequired));
            }
        }
        this.operations = Collections.unmodifiableList(ops);
    }

    public static SpecOperations load(Path specPath) {
        return new SpecOperations(specPath);
    }

    /** The contract used by the test run ({@code -Dcontract.spec}, default contract/openapi.yaml). */
    public static SpecOperations shared() {
        if (shared == null) {
            synchronized (SpecOperations.class) {
                if (shared == null) {
                    shared = new SpecOperations(Paths.get(System.getProperty("contract.spec", DEFAULT_SPEC)));
                }
            }
        }
        return shared;
    }

    public Path specPath() { return specPath; }

    public OpenAPI api() { return api; }

    public String version() { return api.getInfo().getVersion(); }

    public List<SpecOperation> operations() { return operations; }

    public int documentedResponseCount() {
        return operations.stream().mapToInt(o -> o.documentedStatuses().size()).sum();
    }

    /** Operation for a concrete request path; literal paths win over templated ones. */
    public Optional<SpecOperation> match(String method, String concretePath) {
        String m = method.toUpperCase(Locale.ROOT);
        Optional<SpecOperation> literal = operations.stream()
                .filter(o -> o.method().equals(m) && !o.isTemplated() && o.matches(concretePath)).findFirst();
        return literal.isPresent() ? literal : operations.stream()
                .filter(o -> o.method().equals(m) && o.isTemplated() && o.matches(concretePath)).findFirst();
    }

    /** Operation for an exact (method, path template) pair as written in the spec. */
    public Optional<SpecOperation> find(String method, String pathTemplate) {
        String m = method.toUpperCase(Locale.ROOT);
        return operations.stream().filter(o -> o.method().equals(m) && o.pathTemplate().equals(pathTemplate)).findFirst();
    }

    /** Methods the spec defines for an exact path template (empty if the path is unknown). */
    public Set<String> methodsFor(String pathTemplate) {
        Set<String> methods = new TreeSet<>();
        operations.stream().filter(o -> o.pathTemplate().equals(pathTemplate)).forEach(o -> methods.add(o.method()));
        return methods;
    }
}
