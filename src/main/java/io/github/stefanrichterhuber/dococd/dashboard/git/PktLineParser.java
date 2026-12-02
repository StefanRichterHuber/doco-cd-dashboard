package io.github.stefanrichterhuber.dococd.dashboard.git;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Reads the ref advertisement of Git's smart HTTP protocol (GET info/refs?service=git-upload-pack): pkt-lines of
 * "&lt;sha&gt; &lt;ref&gt;", the first one followed by NUL and the capabilities (which name the target of HEAD as
 * symref=HEAD:refs/heads/main).
 */
public final class PktLineParser {

    /** The refs (name to SHA, peeled tags as "refs/tags/x^{}") and the branch HEAD points to, if advertised. */
    public record Refs(Map<String, String> refs, Optional<String> headTarget) {

        /**
         * The commit a reference stands for: HEAD when empty, a branch, a tag (peeled when annotated), a full ref
         * name, or a commit SHA (taken as it is).
         */
        public Optional<Resolved> resolve(Optional<String> reference) {
            if (reference.isEmpty() || reference.get().isBlank() || reference.get().equals("HEAD")) {
                String head = refs.get("HEAD");
                if (head == null && headTarget.isPresent()) {
                    head = refs.get(headTarget.get());
                }
                return Optional.ofNullable(head).map(sha -> new Resolved(headTarget.orElse("HEAD"), sha));
            }
            String ref = reference.get().strip();
            if (ref.matches("[0-9a-fA-F]{40}([0-9a-fA-F]{24})?")) {
                return Optional.of(new Resolved(ref, ref.toLowerCase()));
            }
            for (String candidate : new String[] { ref, "refs/heads/" + ref, "refs/tags/" + ref }) {
                String peeled = refs.get(candidate + "^{}");
                if (peeled != null) {
                    return Optional.of(new Resolved(candidate, peeled));
                }
                String sha = refs.get(candidate);
                if (sha != null) {
                    return Optional.of(new Resolved(candidate, sha));
                }
            }
            return Optional.empty();
        }
    }

    public record Resolved(String ref, String sha) {
    }

    private PktLineParser() {
    }

    public static Refs parse(byte[] body) {
        Map<String, String> refs = new LinkedHashMap<>();
        String headTarget = null;
        int i = 0;
        while (i + 4 <= body.length) {
            int len;
            try {
                len = Integer.parseInt(new String(body, i, 4, StandardCharsets.US_ASCII), 16);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("not a Git smart HTTP response");
            }
            if (len == 0) { // flush-pkt
                i += 4;
                continue;
            }
            if (len < 4 || i + len > body.length) {
                throw new IllegalArgumentException("truncated pkt-line");
            }
            String line = new String(body, i + 4, len - 4, StandardCharsets.UTF_8);
            i += len;
            if (line.startsWith("#") || line.startsWith("ERR ")) {
                if (line.startsWith("ERR ")) {
                    throw new IllegalArgumentException(line.substring(4).strip());
                }
                continue;
            }
            int nul = line.indexOf('\0');
            String refPart = nul >= 0 ? line.substring(0, nul) : line;
            if (nul >= 0) {
                for (String cap : line.substring(nul + 1).strip().split(" ")) {
                    if (cap.startsWith("symref=HEAD:")) {
                        headTarget = cap.substring("symref=HEAD:".length());
                    }
                }
            }
            refPart = refPart.strip();
            int space = refPart.indexOf(' ');
            if (space == 40 || space == 64) {
                String name = refPart.substring(space + 1);
                if (!name.equals("capabilities^{}")) {
                    refs.put(name, refPart.substring(0, space));
                }
            }
        }
        return new Refs(refs, Optional.ofNullable(headTarget));
    }
}
