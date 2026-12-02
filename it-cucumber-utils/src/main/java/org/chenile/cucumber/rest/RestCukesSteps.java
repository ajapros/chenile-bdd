package org.chenile.cucumber.rest;

import com.jayway.jsonpath.JsonPath;
import com.jayway.jsonpath.PathNotFoundException;
import io.cucumber.datatable.DataTable;
import io.cucumber.java.Before;
import io.cucumber.java.en.And;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.http.Method;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import org.apache.commons.text.StringSubstitutor;
import org.chenile.base.response.GenericResponse;
import org.chenile.base.response.ResponseMessage;
import org.chenile.cucumber.CukesContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

import static io.restassured.RestAssured.given;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Cucumber steps that drive a running Chenile server over HTTP with REST Assured.<br/>
 * The Gherkin is the same as the MockMvc steps in chenile-core's cucumber-utils, so a feature file written for a
 * unit test runs unchanged against a deployed server. The target is set with {@code chenile.bdd.target.host}
 * and {@code chenile.bdd.target.port}.<br/>
 * Payload keys are JSON paths relative to {@code $.payload}; values may use {@code ${variables}} stored earlier.
 */
@ActiveProfiles("unittest")
public class RestCukesSteps {

    @Value("${chenile.bdd.target.host}")
    private String targetHost;

    @Value("${chenile.bdd.target.port}")
    private Integer targetPort;

    /**
     * Variables span scenarios (an id stored by one scenario is used by the next), so they live outside the
     * per-scenario context. Cucumber creates a new instance of this class for every scenario.
     */
    private static final Map<String, String> varMap = new HashMap<>();

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final CukesContext context = CukesContext.CONTEXT;

    @Before
    public void before() {
        RestAssured.baseURI = targetHost;
        RestAssured.port = targetPort;
        context.reset();
    }

    // ------------------------------------------------------------------ building and sending a request

    @Given("that {string} equals {string}")
    public void that_varName_equals_varValue(String varName, String varValue) {
        varMap.put(varName, varValue);
    }

    @When("I construct a REST request with header {string} and value {string}")
    public void i_construct_a_REST_request_with_header_and_value(String headerName, String headerValue) {
        Map<String, String> headers = context.get("headers");
        if (headers == null) {
            headers = new HashMap<>();
            context.set("headers", headers);
        }
        headers.put(headerName, headerValue);
    }

    @When("I POST a REST request to URL {string} with payload")
    public void i_POST_REST_request_with_payload(String url, String docString) {
        invokeHTTPMethod(Method.POST, url, docString);
    }

    @When("I DELETE a REST request to URL {string} with payload")
    public void i_DELETE_REST_request_with_payload(String url, String docString) {
        invokeHTTPMethod(Method.DELETE, url, docString);
    }

    @When("I GET a REST request to URL {string}")
    public void i_GET_a_REST_request_to_URL(String url) {
        invokeHTTPMethod(Method.GET, url, null);
    }

    @When("I PUT a REST request to URL {string} with payload")
    public void i_PUT_a_REST_request_to_URL(String url, String docString) {
        invokeHTTPMethod(Method.PUT, url, docString);
    }

    @When("I PATCH a REST request to URL {string} with payload")
    public void i_PATCH_a_REST_request_to_URL(String url, String docString) {
        invokeHTTPMethod(Method.PATCH, url, docString);
    }

    private void invokeHTTPMethod(Method method, String url, String docString) {
        Map<String, String> headers = new HashMap<>();
        Map<String, String> constructed = context.get("headers");
        if (constructed != null) {
            constructed.forEach((name, value) -> headers.put(substituteVariables(name), substituteVariables(value)));
        }
        RequestSpecification request = given()
                .contentType(ContentType.JSON)
                .accept(ContentType.JSON)
                .headers(headers)
                .log().all();
        if (method != Method.GET && docString != null) {
            request.body(substituteVariables(docString));
        }
        Response response = request.request(method, substituteVariables(url)).thenReturn();
        response.then().log().all();
        context.set("response", response);
    }

    // ------------------------------------------------------------------ status and envelope

    @Then("the http status code is {int}")
    public void the_http_status_code_is(Integer statusCode) {
        assertEquals("HTTP status", statusCode.intValue(), response().statusCode());
    }

    @Then("success is true")
    public void success_is_true() {
        assertEquals("$.success", Boolean.TRUE, read("$.success"));
    }

    @Then("success is false")
    public void success_is_false() {
        assertEquals("$.success", Boolean.FALSE, read("$.success"));
    }

    @Then("the top level code is {int}")
    public void the_top_level_code_is(Integer code) {
        assertValue("$.code", String.valueOf(code));
    }

    @Then("the top level subErrorCode is {int}")
    public void the_top_level_subErrorCode_is(Integer code) {
        assertValue("$.subErrorCode", String.valueOf(code));
    }

    @Then("the top level subErrorCode is {string}")
    public void the_top_level_subErrorCode_is(String code) {
        assertValue("$.subErrorCode", substituteVariables(code));
    }

    @Then("the top level description is {string}")
    public void the_top_level_description_is(String description) {
        assertValue("$.description", substituteVariables(description));
    }

    @Then("the error array size is {int}")
    public void the_error_array_size_is(Integer size) {
        Object errors = valueOrNull("$.errors");
        int actual = errors == null ? 0 : sizeOf("$.errors", errors);
        assertEquals("number of errors", size.intValue(), actual);
    }

    // ------------------------------------------------------------------ payload keys

    @Then("the REST expression {string} size is {int}")
    public void the_REST_expression_size_is(String expression, Integer size) {
        String path = "$." + expression;
        assertEquals("size of " + path, size.intValue(), sizeOf(path, read(path)));
    }

    @Then("the REST response is null")
    public void the_REST_response_is_null() {
        assertTrue("Expected no payload but found " + valueOrNull("$.payload"), valueOrNull("$.payload") == null);
    }

    @Then("the REST response is empty")
    public void the_REST_response_is_empty() {
        Object payload = valueOrNull("$.payload");
        assertTrue("Expected an empty payload but found " + payload, isEmpty(payload));
    }

    @Then("the REST response contains key {string}")
    public void the_REST_response_contains_key(String key) {
        String path = payloadPath(key);
        assertTrue("No value at " + path, valueOrNull(path) != null);
    }

    @Then("the REST response does not contain key {string}")
    public void the_REST_response_does_not_contain_key(String key) {
        String path = payloadPath(key);
        Object value = valueOrNull(path);
        assertTrue("Expected no value at " + path + " but found " + value, value == null);
    }

    @Then("the REST response key {string} is {string}")
    public void the_REST_response_key_is(String key, String value) {
        assertValue(payloadPath(key), substituteVariables(value));
    }

    @Then("the value of {string} is {string}")
    public void the_value_of_is(String path, String value) {
        assertValue(path, substituteVariables(value));
    }

    @And("the REST response key {string} contains string {string}")
    public void theRESTResponseKeyContainsString(String key, String value) {
        String path = payloadPath(key);
        String expected = substituteVariables(value);
        String actual = String.valueOf(read(path));
        assertTrue(path + " is \"" + actual + "\" and does not contain \"" + expected + "\"",
                actual.contains(expected));
    }

    // ------------------------------------------------------------------ collections

    @And("the rest response key {string} collection has an item {string}")
    public void theRestResponseKeyCollectionHasAnItem(String key, String item) {
        String expected = substituteVariables(item);
        assertTrue(payloadPath(key) + " has no item \"" + expected + "\"",
                items(key).stream().anyMatch(actual -> expected.equals(String.valueOf(actual))));
    }

    @And("the rest response key {string} collection has an item with values:")
    public void theRestResponseKeyCollectionHasAnItemWithValues(String key, DataTable dataTable) {
        List<String> expectedValues = dataTable.asList();
        if (expectedValues.isEmpty()) {
            throw new IllegalArgumentException("The values table must contain at least one row");
        }
        List<String> actual = items(key).stream().map(String::valueOf).toList();
        for (String value : expectedValues) {
            String expected = substituteVariables(value);
            assertTrue(payloadPath(key) + " has no item \"" + expected + "\"", actual.contains(expected));
        }
    }

    @And("the rest response key {string} collection has an item with keys and values:")
    public void theRestResponseKeyCollectionHasAnItemWithKeysAndValues(String key, DataTable dataTable) {
        assertCollectionHasItemWith(key, keyValuePairs(dataTable));
    }

    @And("the REST response key {string} collection has an item with keys and values:")
    public void theRESTResponseKeyCollectionContainsKeyWithKeysAndValues(String key, DataTable dataTable) {
        assertCollectionHasItemWith(key, keyValuePairs(dataTable));
    }

    @And("the REST response key {string} collection has an item with key {string} and value {string}")
    public void theRESTResponseKeyCollectionContainsKeyWithValue(String key, String itemKey, String value) {
        assertCollectionHasItemWith(key, Map.of(itemKey, substituteVariables(value)));
    }

    private Map<String, String> keyValuePairs(DataTable dataTable) {
        List<Map<String, String>> rows = dataTable.asMaps();
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("The key/value table must contain at least one row");
        }
        Map<String, String> pairs = new HashMap<>();
        for (Map<String, String> row : rows) {
            if (row.get("key") == null || row.get("value") == null) {
                throw new IllegalArgumentException("Each table row must provide key and value columns");
            }
            pairs.put(row.get("key"), substituteVariables(row.get("value")));
        }
        return pairs;
    }

    private void assertCollectionHasItemWith(String key, Map<String, String> pairs) {
        boolean found = items(key).stream()
                .filter(Map.class::isInstance)
                .map(Map.class::cast)
                .anyMatch(item -> pairs.entrySet().stream().allMatch(pair ->
                        item.get(pair.getKey()) != null
                                && pair.getValue().equals(String.valueOf(item.get(pair.getKey())))));
        assertTrue(payloadPath(key) + " has no item with " + pairs, found);
    }

    private List<?> items(String key) {
        String path = payloadPath(key);
        Object value = read(path);
        if (!(value instanceof List<?> list)) {
            throw new AssertionError(path + " is not a collection: " + value);
        }
        return list;
    }

    // ------------------------------------------------------------------ errors and warnings

    @Then("a REST exception is thrown with status {int} and message code {int}")
    public void a_REST_exception_is_thrown_with_status_and_message_code(Integer status, Integer subErrorCode) {
        assertError(status, subErrorCode);
    }

    @Then("a REST exception is thrown with message code {int}")
    public void a_REST_exception_is_thrown_with_message_code(Integer subErrorCode) {
        assertError(400, subErrorCode);
    }

    @Then("a REST exception is thrown with param number {int} value {string}")
    public void a_REST_exception_is_thrown_with_param_number_value(Integer pos, String message) {
        assertValue("$.errors[0].params[" + (pos - 1) + "]", substituteVariables(message));
    }

    @Then("a REST exception is thrown with message {string}")
    public void a_REST_exception_is_thrown_with_message(String exceptionMessage) {
        assertValue("$.description", substituteVariables(exceptionMessage));
    }

    private void assertError(int status, int subErrorCode) {
        assertEquals("HTTP status", status, response().statusCode());
        assertEquals("$.success", Boolean.FALSE, read("$.success"));
        assertValue("$.code", String.valueOf(status));
        if (subErrorCode != 0) {
            assertValue("$.subErrorCode", String.valueOf(subErrorCode));
            assertValue("$.errors[0].subErrorCode", String.valueOf(subErrorCode));
        }
    }

    @Then("a REST warning must be thrown with code {int}")
    public void a_REST_warning_must_be_thrown_with_code(Integer subErrorCode) {
        assertMessage("code " + subErrorCode,
                m -> String.valueOf(subErrorCode).equals(m.getSubErrorCode()));
    }

    @Then("a REST warning must be thrown that says {string} with code {int}")
    public void a_REST_warning_must_be_thrown_that_says_with_code(String warningMessage, Integer subErrorCode) {
        String expected = substituteVariables(warningMessage);
        assertMessage("\"" + expected + "\" with code " + subErrorCode,
                m -> String.valueOf(subErrorCode).equals(m.getSubErrorCode())
                        && expected.equals(m.getDescription()));
    }

    @Then("a REST warning must be thrown that says {string} with code {int} and http status {int}")
    public void a_REST_warning_must_be_thrown_that_says_with_code_and_http_status(
            String warningMessage, Integer subErrorCode, Integer httpStatus) {
        String expected = substituteVariables(warningMessage);
        assertMessage("\"" + expected + "\" with code " + subErrorCode + " and status " + httpStatus,
                m -> String.valueOf(subErrorCode).equals(m.getSubErrorCode())
                        && expected.equals(m.getDescription())
                        && m.getCode() == httpStatus);
    }

    @Then("a REST warning must be thrown with param number {int} value {string}")
    public void a_REST_warning_must_be_thrown_with_param_number_value(Integer pos, String message) {
        String expected = substituteVariables(message);
        assertMessage("param #" + pos + " = \"" + expected + "\"", m -> {
            Object[] params = m.getParams();
            return params != null && params.length >= pos && expected.equals(String.valueOf(params[pos - 1]));
        });
    }

    @Then("a REST warning must be thrown that has field {string}")
    public void a_warning_must_be_thrown_that_has_field(String field) {
        String expected = substituteVariables(field);
        assertMessage("field \"" + expected + "\"", m -> expected.equals(m.getField()));
    }

    private void assertMessage(String description, Predicate<ResponseMessage> matches) {
        List<ResponseMessage> messages = extractGenericResponse().getErrors();
        if (messages != null && messages.stream().anyMatch(matches)) return;
        fail("Unable to find a message with " + description + " in " + response().asString());
    }

    // ------------------------------------------------------------------ storing values

    @Then("store {string} from response to {string}")
    public void store_from_response_to(String expression, String varName) {
        varMap.put(varName, JsonPath.parse(response().asString()).read(expression, String.class));
    }

    /**
     * The step text up to 2.1.37 had two spaces. Kept so that feature files written for it keep working.
     */
    @Then("store {string} from  response to {string}")
    public void store_from_response_to_legacy(String expression, String varName) {
        store_from_response_to(expression, varName);
    }

    @Then("fix and store JSON string {string} as {string} from response")
    public void fixAndStoreJsonString(String expression, String alias) {
        String value = JsonPath.parse(response().asString()).read(expression, String.class);
        String fixedJson;
        try {
            objectMapper.readTree(value);
            fixedJson = value;
        } catch (Exception notJson) {
            fixedJson = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"")
                    .replace("\n", "\\n").replace("\r", "\\r") + "\"";
        }
        varMap.put(alias, objectMapper.writeValueAsString(fixedJson));
    }

    // ------------------------------------------------------------------ helpers

    private Response response() {
        Response response = context.get("response");
        if (response == null) {
            throw new IllegalStateException("No REST request has been sent in this scenario");
        }
        return response;
    }

    private GenericResponse<?> extractGenericResponse() {
        return objectMapper.readValue(response().asString(), GenericResponse.class);
    }

    private String payloadPath(String key) {
        return "$.payload." + key;
    }

    /** The value at a JSON path; fails the step if the path is not in the response. */
    private Object read(String path) {
        try {
            return JsonPath.parse(response().asString()).read(path);
        } catch (PathNotFoundException e) {
            throw new AssertionError("No value at " + path + " in " + response().asString());
        }
    }

    /** The value at a JSON path, or null when the path is absent. */
    private Object valueOrNull(String path) {
        try {
            return JsonPath.parse(response().asString()).read(path);
        } catch (PathNotFoundException e) {
            return null;
        }
    }

    /** Compares as text, as MockMvc's jsonPath().value(String) does: "200" matches the number 200. */
    private void assertValue(String path, String expected) {
        Object actual = read(path);
        if (actual == null || !Objects.equals(expected, String.valueOf(actual))) {
            fail(path + ": expected \"" + expected + "\" but was \"" + actual + "\"");
        }
    }

    private int sizeOf(String path, Object value) {
        if (value instanceof Collection<?> collection) return collection.size();
        if (value instanceof Map<?, ?> map) return map.size();
        if (value instanceof String string) return string.length();
        throw new AssertionError(path + " has no size: " + value);
    }

    private boolean isEmpty(Object value) {
        return value == null
                || (value instanceof String string && string.isEmpty())
                || (value instanceof Collection<?> collection && collection.isEmpty())
                || (value instanceof Map<?, ?> map && map.isEmpty());
    }

    private String substituteVariables(String s) {
        if (varMap.isEmpty()) return s;
        return new StringSubstitutor(varMap).replace(s);
    }
}
