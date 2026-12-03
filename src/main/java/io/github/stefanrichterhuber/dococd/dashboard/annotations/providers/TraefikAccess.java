package io.github.stefanrichterhuber.dococd.dashboard.annotations.providers;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.annotation.Priority;
import jakarta.inject.Singleton;

import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Badge;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Scope;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.AnnotationProvider;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.AnnotationSource;

/**
 * Badges for the Traefik middlewares of a container's HTTP routers that decide who gets in: an IP allowlist ("private
 * IPs only" when it only admits private, loopback and link-local ranges), authentication (basic, digest, forward
 * auth) and a redirect to https. Middlewares defined on this container are resolved from its labels; one defined
 * elsewhere (name@file, @redis ...) is shown by name.
 */
@Singleton
@Priority(60)
public class TraefikAccess implements AnnotationProvider {

    private static final String MIDDLEWARES = "traefik.http.middlewares.";
    private static final Pattern ROUTER_MIDDLEWARES = Pattern
            .compile(Pattern.quote(TraefikLinks.ROUTERS) + "([^.]+)\\.middlewares");

    @Override
    public String id() {
        return "traefik-access";
    }

    @Override
    public List<Annotation> annotate(AnnotationSource s) {
        if (!TraefikLinks.enabled(s)) {
            return List.of();
        }
        List<Annotation> result = new ArrayList<>();
        for (String key : new TreeSet<>(s.labels().keySet())) {
            Matcher m = ROUTER_MIDDLEWARES.matcher(key);
            if (!m.matches()) {
                continue;
            }
            for (String reference : s.label(key).split(",")) {
                String ref = reference.strip();
                if (ref.isEmpty()) {
                    continue;
                }
                int at = ref.indexOf('@');
                String name = at < 0 ? ref : ref.substring(0, at);
                String provider = at < 0 ? "docker" : ref.substring(at + 1);
                String prefix = MIDDLEWARES + name + ".";
                List<String> definition = s.labels().keySet().stream().filter(k -> k.startsWith(prefix)).sorted()
                        .toList();
                if (!"docker".equals(provider) || definition.isEmpty()) {
                    result.add(new Badge(Scope.CONTAINER, List.of(key), false, "neutral", "middleware " + ref,
                            "Traefik middleware " + ref + ", defined outside this container"));
                    continue;
                }
                Badge badge = badge(s, ref, prefix, definition, key);
                if (badge != null) {
                    result.add(badge);
                }
            }
        }
        return result;
    }

    private static Badge badge(AnnotationSource s, String ref, String prefix, List<String> definition,
            String routerKey) {
        String type = definition.getFirst().substring(prefix.length()).split("\\.")[0].toLowerCase(Locale.ROOT);
        List<String> labels = new ArrayList<>(List.of(routerKey));
        labels.addAll(definition);
        return switch (type) {
            case "ipallowlist", "ipwhitelist" -> {
                String ranges = definition.stream().filter(k -> k.toLowerCase(Locale.ROOT).endsWith(".sourcerange"))
                        .map(s::label).findFirst().orElse("");
                boolean privateOnly = !ranges.isBlank() && List.of(ranges.split(",")).stream().map(String::strip)
                        .filter(r -> !r.isEmpty()).allMatch(TraefikAccess::privateRange);
                yield new Badge(Scope.CONTAINER, labels, false, privateOnly ? "success" : "neutral",
                        privateOnly ? "private IPs only" : "IP allowlist",
                        "Traefik middleware " + ref + " admits only " + ranges);
            }
            case "basicauth", "digestauth" -> new Badge(Scope.CONTAINER, labels, false, "success", "auth",
                    ("basicauth".equals(type) ? "Basic" : "Digest") + " authentication (Traefik middleware " + ref
                            + ")");
            case "forwardauth" -> new Badge(Scope.CONTAINER, labels, false, "success", "auth",
                    "Forward authentication (Traefik middleware " + ref + ")");
            case "redirectscheme" -> {
                String scheme = definition.stream().filter(k -> k.toLowerCase(Locale.ROOT).endsWith(".scheme"))
                        .map(s::label).findFirst().orElse("");
                yield "https".equalsIgnoreCase(scheme.strip())
                        ? new Badge(Scope.CONTAINER, labels, false, "neutral", "redirect to https",
                                "HTTP requests are redirected to https (Traefik middleware " + ref + ")")
                        : null;
            }
            default -> null;
        };
    }

    /** Whether a CIDR range (or single address) lies within private, loopback or link-local address space. */
    static boolean privateRange(String cidr) {
        try {
            String[] parts = cidr.split("/");
            String address = parts[0].strip();
            if (!address.matches("[0-9A-Fa-f:.]+")) {
                return false; // only literal addresses, no name lookups
            }
            InetAddress ip = InetAddress.getByName(address);
            int bits = ip.getAddress().length * 8;
            int prefix = parts.length > 1 ? Integer.parseInt(parts[1].strip()) : bits;
            if (prefix < 0 || prefix > bits) {
                return false;
            }
            byte[] a = ip.getAddress();
            if (a.length == 4) {
                int first = a[0] & 0xff;
                int second = a[1] & 0xff;
                return first == 10 && prefix >= 8
                        || first == 172 && (second & 0xf0) == 16 && prefix >= 12
                        || first == 192 && second == 168 && prefix >= 16
                        || first == 127 && prefix >= 8
                        || first == 169 && second == 254 && prefix >= 16;
            }
            int first = a[0] & 0xff;
            return ip.isLoopbackAddress() && prefix == 128
                    || (first & 0xfe) == 0xfc && prefix >= 7
                    || first == 0xfe && (a[1] & 0xc0) == 0x80 && prefix >= 10;
        } catch (Exception e) {
            return false;
        }
    }
}
