package io.github.stefanrichterhuber.dococd.dashboard.git;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import org.junit.jupiter.api.Test;

class PktLineParserTest {

    private static byte[] fixture(String name) throws IOException {
        try (InputStream in = PktLineParserTest.class.getResourceAsStream("/wiremock/__files/" + name)) {
            return in.readAllBytes();
        }
    }

    @Test
    void resolvesBranchesAndHead() throws IOException {
        var refs = PktLineParser.parse(fixture("shop-info-refs.bin"));
        assertEquals(Optional.of("refs/heads/main"), refs.headTarget());
        var main = refs.resolve(Optional.of("main")).orElseThrow();
        assertEquals("refs/heads/main", main.ref());
        assertEquals("3f1c2a9b8e7d6c5b4a3928170615f4e3d2c1b0a9", main.sha());
        assertEquals("refs/heads/main", refs.resolve(Optional.empty()).orElseThrow().ref());
        assertEquals("9a8b7c6d5e4f30211203f4e5d6c7b8a9f0e1d2c3",
                refs.resolve(Optional.of("refs/heads/develop")).orElseThrow().sha());
        assertTrue(refs.resolve(Optional.of("nope")).isEmpty());
    }

    @Test
    void peelsAnnotatedTags() throws IOException {
        var refs = PktLineParser.parse(fixture("docs-info-refs.bin"));
        var tag = refs.resolve(Optional.of("v1.0")).orElseThrow();
        assertEquals("refs/tags/v1.0", tag.ref());
        assertEquals("b4c5d6e7f8091a2b3c4d5e6f708192a3b4c5d6e7", tag.sha());
    }

    @Test
    void rejectsNonGitAnswers() {
        assertThrows(IllegalArgumentException.class,
                () -> PktLineParser.parse("<html>login</html>".getBytes(StandardCharsets.UTF_8)));
        assertThrows(IllegalArgumentException.class,
                () -> PktLineParser.parse("0012ERR access denied0000".getBytes(StandardCharsets.UTF_8)));
    }
}
