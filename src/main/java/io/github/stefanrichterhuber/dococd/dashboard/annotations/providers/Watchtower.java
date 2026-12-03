package io.github.stefanrichterhuber.dococd.dashboard.annotations.providers;

import java.util.List;

import jakarta.annotation.Priority;
import jakarta.inject.Singleton;

import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Badge;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Scope;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.AnnotationProvider;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.AnnotationSource;

/** Whether Watchtower updates the container's image (com.centurylinklabs.watchtower.enable). */
@Singleton
@Priority(50)
public class Watchtower implements AnnotationProvider {

    static final String LABEL = "com.centurylinklabs.watchtower.enable";

    @Override
    public String id() {
        return "watchtower";
    }

    @Override
    public List<Annotation> annotate(AnnotationSource s) {
        String value = s.label(LABEL);
        if (value == null) {
            return List.of();
        }
        return switch (value.strip().toLowerCase()) {
            case "false" -> List.of(new Badge(Scope.CONTAINER, List.of(LABEL), false, "neutral", "auto-update off",
                    "Watchtower leaves this container alone (" + LABEL + "=false)"));
            case "true" -> List.of(new Badge(Scope.CONTAINER, List.of(LABEL), false, "brand", "Watchtower updates",
                    "Watchtower updates this container's image (" + LABEL + "=true)"));
            default -> List.of();
        };
    }
}
