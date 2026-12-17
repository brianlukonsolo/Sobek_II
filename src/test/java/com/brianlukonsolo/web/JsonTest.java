package com.brianlukonsolo.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonTest {

    @Test
    void parsesEveryKindOfValue() {
        Object parsed = Json.parse("""
                { "text": "a\\"b\\\\c\\n\\u00e9\\ud83d\\ude00", "int": -12, "dec": 1.50, "exp": 2E+3,
                  "yes": true, "no": false, "nothing": null, "list": [1, [], {}], "empty": {} }
                """);

        Map<?, ?> map = (Map<?, ?>) parsed;
        assertEquals(List.of("text", "int", "dec", "exp", "yes", "no", "nothing", "list", "empty"),
                List.copyOf(map.keySet()), "keys keep document order");
        assertEquals("a\"b\\c\né\uD83D\uDE00", map.get("text"));
        assertEquals(new BigDecimal("-12"), map.get("int"));
        assertEquals(new BigDecimal("1.50"), map.get("dec"));
        assertEquals(0, new BigDecimal("2000").compareTo((BigDecimal) map.get("exp")));
        assertEquals(Boolean.TRUE, map.get("yes"));
        assertEquals(Boolean.FALSE, map.get("no"));
        assertNull(map.get("nothing"));
        assertTrue(map.containsKey("nothing"));
        assertEquals(List.of(BigDecimal.ONE, List.of(), Map.of()), map.get("list"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "", "{", "[1,]", "{\"a\":1,}", "{a:1}", "\"unterminated", "01", "1.", "-", "1e", "tru",
            "{\"a\" 1}", "[1 2]", "\"bad \\x escape\"", "\"\\u12\"", "\"tab\there\"", "{} extra", "NaN"
    })
    void rejectsInvalidJson(String text) {
        Json.JsonException e = assertThrows(Json.JsonException.class, () -> Json.parse(text));
        assertTrue(e.getMessage().contains("at character"), e.getMessage());
    }

    @Test
    void rejectsDeeplyNestedDocumentsInsteadOfOverflowingTheStack() {
        String deep = "[".repeat(10_000) + "]".repeat(10_000);
        Json.JsonException e = assertThrows(Json.JsonException.class, () -> Json.parse(deep));
        assertTrue(e.getMessage().contains("nested"), e.getMessage());
    }

    @Test
    void writesValuesAndEscapesStrings() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("text", "quote\" backslash\\ newline\n tab\t control\u0001 line\u2028");
        map.put("int", 42);
        map.put("long", 9_000_000_000L);
        map.put("decimal", new BigDecimal("0.00010"));
        map.put("nan", Double.NaN);
        map.put("infinite", Double.POSITIVE_INFINITY);
        map.put("double", 42.5);
        map.put("null", null);
        map.put("list", Arrays.asList(true, null, "x"));

        assertEquals("{\"text\":\"quote\\\" backslash\\\\ newline\\n tab\\t control\\u0001 line\\u2028\","
                        + "\"int\":42,\"long\":9000000000,\"decimal\":0.00010,\"nan\":null,\"infinite\":null,"
                        + "\"double\":42.5,\"null\":null,\"list\":[true,null,\"x\"]}",
                Json.write(map));
    }

    @Test
    void writtenJsonParsesBackToTheSameValues() {
        Map<String, Object> original = new LinkedHashMap<>();
        original.put("name", "EURUSD.m5.csv \u00e9\uD83D\uDE00 \"quoted\"");
        original.put("values", List.of(new BigDecimal("1.19327"), new BigDecimal("-0.00056")));
        original.put("nested", Map.of("ok", true));

        assertEquals(original, Json.parse(Json.write(original)));
    }

    @Test
    void refusesValuesWithoutAJsonForm() {
        assertThrows(IllegalArgumentException.class, () -> Json.write(new Object()));
    }
}
