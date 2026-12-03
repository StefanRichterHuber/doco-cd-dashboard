package io.github.stefanrichterhuber.dococd.dashboard.annotations;

import java.util.List;

/**
 * Turns labels and ports of a container (or Swarm service) into {@link Annotation}s. Each provider is a CDI bean
 * (e.g. {@code @Singleton}); all of them are found automatically and run in the order of their
 * {@code @jakarta.annotation.Priority} (highest first). To add a kind of label: write one more provider. When none of
 * the existing kinds fits, add a record to {@link Annotation} and a web component for it in
 * components/annotations/ of the frontend.
 * <p>
 * Providers get only labels that are not masked (dashboard.masked-labels). They return data, never HTML; links are
 * checked by {@link Annotations} and dropped unless they are absolute http(s) URLs. A provider that throws is skipped
 * for that container.
 */
public interface AnnotationProvider {

    /** Short id, used in dashboard.annotations.disabled. */
    String id();

    /** The annotations for one container or service; an empty list when there is nothing to show. */
    List<Annotation> annotate(AnnotationSource source);
}
