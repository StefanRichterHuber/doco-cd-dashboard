package io.github.stefanrichterhuber.dococd.dashboard.web;

import org.eclipse.microprofile.config.ConfigProvider;

import io.quarkus.qute.TemplateGlobal;

/** Values every template can use. */
@TemplateGlobal
public class TemplateGlobals {

    /** The base URL of all relative links: quarkus.http.root-path, ending with a slash. */
    static String base() {
        String root = ConfigProvider.getConfig().getOptionalValue("quarkus.http.root-path", String.class).orElse("/");
        return root.endsWith("/") ? root : root + "/";
    }

    /** Whether the dashboard runs without login (dashboard.auth.mode none). */
    static boolean noLogin() {
        return "none".equalsIgnoreCase(ConfigProvider.getConfig()
                .getOptionalValue("dashboard.auth.mode", String.class).orElse("oidc").strip());
    }

    /** Without login: the role everyone has, in lower case. */
    static String anonymousRole() {
        return ConfigProvider.getConfig().getOptionalValue("dashboard.auth.anonymous-role", String.class)
                .orElse("viewer").strip().toLowerCase();
    }
}
