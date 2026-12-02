package org.chenile.cucumber.rest;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.cucumber.cucumberexpressions.Argument;
import io.cucumber.cucumberexpressions.Expression;
import io.cucumber.cucumberexpressions.ExpressionFactory;
import io.cucumber.cucumberexpressions.ParameterTypeRegistry;
import io.cucumber.datatable.DataTable;
import io.cucumber.datatable.DataTableTypeRegistry;
import io.cucumber.datatable.DataTableTypeRegistryTableConverter;
import io.cucumber.java.en.And;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the integration steps against a small local HTTP server that answers like a Chenile service.
 */
class RestCukesStepsTest {

    private static final String SUCCESS = """
            {"success":true,"code":"200","subErrorCode":0,"description":"ok","severity":null,"errors":null,
             "payload":{"id":"ORD-1","tenant":"%s","status":"OPEN","note":"","tags":["urgent","billing"],
                        "items":[{"sku":"SKU-1","qty":1},{"sku":"SKU-42","qty":2}]}}""";
    private static final String WARNING = """
            {"success":true,"code":"200","subErrorCode":"0","description":"ok","severity":"WARN",
             "errors":[{"code":"200","subErrorCode":"1200","description":"stock is low","field":"qty",
                        "params":["SKU-42"],"severity":"WARN"}],
             "payload":{"id":"ORD-2"}}""";
    private static final String ERROR = """
            {"success":false,"code":"400","subErrorCode":"1100","description":"item is required","severity":"ERROR",
             "errors":[{"code":"400","subErrorCode":"1100","description":"item is required","field":"item",
                        "params":["item"],"severity":"ERROR"}]}""";

    private HttpServer server;
    private RestCukesSteps steps;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/order", this::order);
        server.createContext("/warning", exchange -> respond(exchange, 200, WARNING));
        server.createContext("/error", exchange -> respond(exchange, 400, ERROR));
        server.start();

        steps = new RestCukesSteps();
        ReflectionTestUtils.setField(steps, "targetHost", "http://localhost");
        ReflectionTestUtils.setField(steps, "targetPort", server.getAddress().getPort());
        steps.before();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private void order(HttpExchange exchange) throws IOException {
        String tenant = exchange.getRequestHeaders().getFirst("x-chenile-tenant-id");
        respond(exchange, 200, SUCCESS.formatted(tenant));
    }

    private void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    @Test
    void everyStepExpressionCompilesAndMatchesItsMethod() {
        ExpressionFactory expressions = new ExpressionFactory(new ParameterTypeRegistry(Locale.ENGLISH));
        List<String> problems = new ArrayList<>();
        for (Method method : RestCukesSteps.class.getDeclaredMethods()) {
            String source = stepText(method);
            if (source == null) continue;
            try {
                Expression expression = expressions.createExpression(source);
                String sample = source.replace("{int}", "7").replace("{string}", "\"x\"");
                List<Argument<?>> arguments = expression.match(sample);
                Class<?>[] parameters = method.getParameterTypes();
                int extra = parameters.length - (arguments == null ? -1 : arguments.size());
                if (arguments == null || extra < 0 || extra > 1) {
                    problems.add(source + ": " + parameters.length + " parameters for " + arguments);
                    continue;
                }
                for (int i = 0; i < arguments.size(); i++) {
                    Object value = arguments.get(i).getValue();
                    if (!parameters[i].isInstance(value)) {
                        problems.add(source + ": parameter " + (i + 1) + " is " + parameters[i].getSimpleName()
                                + " but the expression gives " + value.getClass().getSimpleName());
                    }
                }
                if (extra == 1) {
                    Class<?> last = parameters[parameters.length - 1];
                    if (last != String.class && last != DataTable.class) {
                        problems.add(source + ": the extra parameter must be a doc string or a data table");
                    }
                }
            } catch (RuntimeException e) {
                problems.add(source + ": " + e.getMessage());
            }
        }
        assertTrue(problems.isEmpty(), String.join("\n", problems));
    }

    private String stepText(Method method) {
        if (method.isAnnotationPresent(Given.class)) return method.getAnnotation(Given.class).value();
        if (method.isAnnotationPresent(When.class)) return method.getAnnotation(When.class).value();
        if (method.isAnnotationPresent(Then.class)) return method.getAnnotation(Then.class).value();
        if (method.isAnnotationPresent(And.class)) return method.getAnnotation(And.class).value();
        return null;
    }

    @Test
    void headersCarrySubstitutedVariablesAndAssertionsReadTheResponse() {
        steps.that_varName_equals_varValue("tenant", "tenant0");
        steps.i_construct_a_REST_request_with_header_and_value("x-chenile-tenant-id", "${tenant}");
        steps.i_POST_REST_request_with_payload("/order", "{\"item\":\"book\"}");

        steps.the_http_status_code_is(200);
        steps.success_is_true();
        steps.the_top_level_code_is(200);
        steps.the_REST_response_key_is("tenant", "tenant0");
        steps.the_REST_response_contains_key("status");
        steps.the_REST_response_does_not_contain_key("missing");
        steps.theRESTResponseKeyContainsString("status", "OP");
        steps.the_REST_expression_size_is("payload.tags", 2);
        steps.the_error_array_size_is(0);
        steps.the_value_of_is("$.payload.items[1].qty", "2");
        steps.theRestResponseKeyCollectionHasAnItem("tags", "urgent");
        steps.theRestResponseKeyCollectionHasAnItemWithValues("tags",
                table(List.of(List.of("billing"), List.of("urgent"))));
        steps.theRestResponseKeyCollectionHasAnItemWithKeysAndValues("items",
                table(List.of(List.of("key", "value"), List.of("sku", "SKU-42"), List.of("qty", "2"))));
        steps.theRESTResponseKeyCollectionContainsKeyWithValue("items", "sku", "SKU-1");

        assertThrows(AssertionError.class, () -> steps.the_REST_response_key_is("tenant", "tenant1"));
        assertThrows(AssertionError.class, () -> steps.theRestResponseKeyCollectionHasAnItem("tags", "other"));
    }

    private DataTable table(List<List<String>> rows) {
        return DataTable.create(rows,
                new DataTableTypeRegistryTableConverter(new DataTableTypeRegistry(Locale.ENGLISH)));
    }

    @Test
    void aStoredValueIsUsedInTheNextRequest() {
        steps.i_construct_a_REST_request_with_header_and_value("x-chenile-tenant-id", "tenant0");
        steps.i_POST_REST_request_with_payload("/order", "{}");
        steps.store_from_response_to("$.payload.id", "id");

        steps.before();   // a new scenario
        steps.i_GET_a_REST_request_to_URL("/order?id=${id}");
        steps.the_REST_response_key_is("id", "${id}");
        steps.the_REST_response_key_is("id", "ORD-1");
    }

    @Test
    void errorsAreChecked() {
        steps.i_POST_REST_request_with_payload("/error", "{}");

        steps.success_is_false();
        steps.a_REST_exception_is_thrown_with_status_and_message_code(400, 1100);
        steps.a_REST_exception_is_thrown_with_message_code(1100);
        steps.a_REST_exception_is_thrown_with_message("item is required");
        steps.a_REST_exception_is_thrown_with_param_number_value(1, "item");
        steps.the_top_level_subErrorCode_is(1100);
        steps.the_top_level_description_is("item is required");
        steps.the_error_array_size_is(1);
        steps.the_REST_response_is_null();

        assertThrows(AssertionError.class, () -> steps.a_REST_exception_is_thrown_with_message_code(1101));
    }

    @Test
    void warningsAreChecked() {
        steps.i_GET_a_REST_request_to_URL("/warning");

        steps.success_is_true();
        steps.a_REST_warning_must_be_thrown_with_code(1200);
        steps.a_REST_warning_must_be_thrown_that_says_with_code("stock is low", 1200);
        steps.a_REST_warning_must_be_thrown_that_says_with_code_and_http_status("stock is low", 1200, 200);
        steps.a_REST_warning_must_be_thrown_with_param_number_value(1, "SKU-42");
        steps.a_warning_must_be_thrown_that_has_field("qty");

        assertThrows(AssertionError.class, () -> steps.a_REST_warning_must_be_thrown_with_code(1201));
    }

    @Test
    void anAssertionBeforeAnyRequestSaysSo() {
        IllegalStateException e = assertThrows(IllegalStateException.class, steps::success_is_true);
        assertEquals("No REST request has been sent in this scenario", e.getMessage());
    }
}
