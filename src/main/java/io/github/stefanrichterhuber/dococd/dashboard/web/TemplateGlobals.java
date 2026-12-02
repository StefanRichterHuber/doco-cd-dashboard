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
}
