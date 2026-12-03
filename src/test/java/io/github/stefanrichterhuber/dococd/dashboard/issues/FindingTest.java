package io.github.stefanrichterhuber.dococd.dashboard.issues;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import org.junit.jupiter.api.Test;

class FindingTest {

    @Test
    void whatChangesBetweenOccurrencesIsCollapsed() {
        assertEquals("ERROR payment provider timed out after <n> ms (order <n>)",
                Finding.signature("ERROR payment provider timed out after 3000 ms (order 4711)"));
        assertEquals("user <str> not found in <str>", Finding.signature("user 'bob' not found in \"users\""));
        assertEquals("request <id> failed", Finding.signature("request 3f2504e0-4f89-11d3-9a0c-0305e82c3301 failed"));
        assertEquals("commit <hex> missing at <hex>", Finding.signature("commit 3f1c2a9b8e7d missing at 0x7ffd5e8c"));
        assertEquals("facade decade failed", Finding.signature("facade  decade\tfailed"), "words stay");
        assertEquals("at <n> on <n>", Finding.signature("at 10:15:00 on 2026"), "times and versions are one number");
    }

    @Test
    void theSameErrorWithOtherNumbersIsOneFinding() {
        Finding a = Finding.error("app", "timed out after 3000 ms", 1, "t1");
        Finding b = Finding.error("app", "timed out after 2950 ms", 1, "t2");
        assertEquals(a.hash(), b.hash());
        assertNotEquals(a.hash(), Finding.error("db", "timed out after 3000 ms", 1, "t1").hash(),
                "another service is another finding");
        assertEquals(12, a.hash().length());
    }

    @Test
    void anAlertIsNewEachTimeItStartsFiring() {
        Finding a = Finding.alert("LogCrash", "shop", null, "crashed", "2026-12-03T10:00:00.123456Z");
        assertEquals(a.hash(), Finding.alert("LogCrash", "shop", null, "other text", "2026-12-03T10:00:00Z").hash(),
                "summary and fractions of a second do not matter");
        assertNotEquals(a.hash(), Finding.alert("LogCrash", "shop", null, "crashed", "2026-12-03T12:00:00Z").hash());
        assertNotEquals(a.hash(), Finding.alert("LogCrash", "shop", "app", "crashed", "2026-12-03T10:00:00Z").hash());
        assertEquals("LogCrash: crashed", a.text());
    }
}
