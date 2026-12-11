package com.pms.platform.scope;

import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.domain.Specification;

/** Data-layer scope filter. An empty id set matches nothing (never "everything"). */
public final class ScopedSpec {

    private ScopedSpec() { }

    public static <T> Specification<T> idIn(String attribute, Set<UUID> ids) {
        return (root, query, cb) -> ids.isEmpty() ? cb.disjunction() : root.get(attribute).in(ids);
    }
}
