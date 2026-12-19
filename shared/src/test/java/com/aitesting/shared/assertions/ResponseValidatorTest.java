package com.aitesting.shared.assertions;

import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * ResponseValidatorTest — unit tests for withinSla(long) and fieldEquals.
 *
 * ResponseValidator reads elapsed time from Response.getTime() and fields from
 * Response.jsonPath(), so a mocked Response with those stubbed is all that is
 * needed. fieldEquals tests use a real JsonPath over a JSON string, so the
 * Java types (Integer, Long, Float) are the ones RestAssured really returns.
 */
@DisplayName("ResponseValidator")
class ResponseValidatorTest {

    @Test
    @DisplayName("passes when under the limit, throws with the limit value when over")
    void withinSla_explicitLimit() {
        Response fast = mock(Response.class);
        when(fast.getTime()).thenReturn(7_999L);
        assertDoesNotThrow(() -> ResponseValidator.from(fast).withinSla(8_000L));

        Response slow = mock(Response.class);
        when(slow.getTime()).thenReturn(8_001L);
        AssertionError error = assertThrows(AssertionError.class,
                () -> ResponseValidator.from(slow).withinSla(8_000L));
        assertTrue(error.getMessage().contains("Response time 8001ms exceeded SLA 8000ms"),
                "Unexpected message: " + error.getMessage());
    }

    // ── fieldEquals ───────────────────────────────────────────────────────────

    private static Response withBody(String json) {
        Response response = mock(Response.class);
        when(response.jsonPath()).thenReturn(new JsonPath(json));
        return response;
    }

    @Test
    @DisplayName("fieldEquals: Long expected matches the Integer JsonPath returns (445456L vs 445456)")
    void fieldEquals_longMatchesInteger() {
        Response response = withBody("{\"id\":445456}");
        // Precondition: JsonPath really hands back an Integer here
        assertEquals(Integer.class, response.jsonPath().get("id").getClass());
        assertDoesNotThrow(() -> ResponseValidator.from(response).fieldEquals("id", 445456L));
    }

    @Test
    @DisplayName("fieldEquals: 445456L still does not equal 445457")
    void fieldEquals_differentNumberFails() {
        Response response = withBody("{\"id\":445457}");
        AssertionError error = assertThrows(AssertionError.class,
                () -> ResponseValidator.from(response).fieldEquals("id", 445456L));
        assertTrue(error.getMessage().contains("Field 'id'"), "Unexpected message: " + error.getMessage());
        assertTrue(error.getMessage().contains("445456"), "Unexpected message: " + error.getMessage());
        assertTrue(error.getMessage().contains("445457"), "Unexpected message: " + error.getMessage());
    }

    @Test
    @DisplayName("fieldEquals: Integer expected matches the Long JsonPath returns for a large id")
    void fieldEquals_integerMatchesLong() {
        Response response = withBody("{\"id\":9223372036854775000,\"small\":7}");
        assertEquals(Long.class, response.jsonPath().get("id").getClass());
        assertDoesNotThrow(() -> ResponseValidator.from(response)
                .fieldEquals("id", 9223372036854775000L)
                .fieldEquals("small", 7L));
        assertThrows(AssertionError.class,
                () -> ResponseValidator.from(response).fieldEquals("id", 9223372036854774999L));
    }

    @Test
    @DisplayName("fieldEquals: decimals compare by value (Float 1.5 vs Double 1.5 and 1.50 BigDecimal)")
    void fieldEquals_decimalsByValue() {
        Response response = withBody("{\"price\":1.5,\"tenth\":0.1}");
        assertDoesNotThrow(() -> ResponseValidator.from(response)
                .fieldEquals("price", 1.5d)
                .fieldEquals("price", new java.math.BigDecimal("1.50"))
                .fieldEquals("tenth", 0.1d));
        assertThrows(AssertionError.class,
                () -> ResponseValidator.from(response).fieldEquals("price", 2));
    }

    @Test
    @DisplayName("fieldEquals: non-numbers stay exact (a string never equals a number)")
    void fieldEquals_nonNumbersExact() {
        Response response = withBody("{\"message\":\"445456\",\"name\":\"Buddy\",\"done\":true}");
        assertDoesNotThrow(() -> ResponseValidator.from(response)
                .fieldEquals("message", "445456")
                .fieldEquals("name", "Buddy")
                .fieldEquals("done", true));
        assertThrows(AssertionError.class,
                () -> ResponseValidator.from(response).fieldEquals("message", 445456L));
        assertThrows(AssertionError.class,
                () -> ResponseValidator.from(response).fieldEquals("name", "buddy"));
        assertThrows(AssertionError.class,
                () -> ResponseValidator.from(response).fieldEquals("done", "true"));
    }

    @Test
    @DisplayName("fieldEquals: a missing field does not equal a number or a string")
    void fieldEquals_missingField() {
        Response response = withBody("{\"id\":1}");
        assertThrows(AssertionError.class,
                () -> ResponseValidator.from(response).fieldEquals("missing", 1L));
        assertThrows(AssertionError.class,
                () -> ResponseValidator.from(response).fieldEquals("missing", "x"));
        assertDoesNotThrow(() -> ResponseValidator.from(response).fieldEquals("missing", null));
    }
}
