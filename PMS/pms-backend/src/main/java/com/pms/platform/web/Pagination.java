package com.pms.platform.web;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.springframework.http.ResponseEntity;

/**
 * Shared offset-pagination, keyset-cursor header, and whitelisted sorting helpers (doc 08 §2).
 * Response body remains a bare JSON array with total count in X-Total-Count (or next cursor in X-Next-Cursor).
 */
public final class Pagination {

    public static final int DEFAULT_SIZE = 50;
    public static final int MAX_SIZE = 200;
    public static final String HEADER_TOTAL_COUNT = "X-Total-Count";
    public static final String HEADER_NEXT_CURSOR = "X-Next-Cursor";

    private Pagination() {}

    public static int clampPage(int page) {
        return Math.max(0, page);
    }

    public static int clampSize(Integer size) {
        if (size == null) {
            return DEFAULT_SIZE;
        }
        return Math.min(MAX_SIZE, Math.max(1, size));
    }

    public static <T> ResponseEntity<List<T>> paged(List<T> all, int page, int size) {
        int safePage = clampPage(page);
        int safeSize = clampSize(size);
        int total = all.size();
        int from = Math.min(safePage * safeSize, total);
        int to = Math.min(from + safeSize, total);
        List<T> slice = from == 0 && to == total ? all : all.subList(from, to);
        return ResponseEntity.ok()
                .header(HEADER_TOTAL_COUNT, String.valueOf(total))
                .body(slice);
    }

    public static <T> ResponseEntity<List<T>> paged(List<T> all, int page, int size, List<String> sort,
                                                    Map<String, Comparator<T>> allowedSorts) {
        if (sort != null && !sort.isEmpty() && allowedSorts != null && !allowedSorts.isEmpty()) {
            Comparator<T> combined = buildComparator(sort, allowedSorts);
            if (combined != null) {
                return paged(all.stream().sorted(combined).toList(), page, size);
            }
        }
        return paged(all, page, size);
    }

    public static <T> ResponseEntity<List<T>> keyset(List<T> rowsPlusOne, int limit, Function<T, String> cursorOf) {
        int safeLimit = clampSize(limit);
        boolean hasMore = rowsPlusOne.size() > safeLimit;
        List<T> items = hasMore ? rowsPlusOne.subList(0, safeLimit) : rowsPlusOne;
        ResponseEntity.BodyBuilder builder = ResponseEntity.ok();
        if (hasMore && !items.isEmpty()) {
            builder.header(HEADER_NEXT_CURSOR, cursorOf.apply(items.get(items.size() - 1)));
        }
        return builder.body(items);
    }

    public static <T> Comparator<T> buildComparator(List<String> sortParams, Map<String, Comparator<T>> allowedSorts) {
        Comparator<T> combined = null;
        for (String raw : sortParams) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String[] parts = raw.split(",", 2);
            String field = parts[0].trim();
            Comparator<T> base = allowedSorts.get(field);
            if (base == null) {
                throw new IllegalArgumentException("Unsupported sort field: " + field);
            }
            boolean desc = parts.length > 1 && "desc".equalsIgnoreCase(parts[1].trim());
            Comparator<T> step = desc ? base.reversed() : base;
            combined = combined == null ? step : combined.thenComparing(step);
        }
        return combined;
    }
}
