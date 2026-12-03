package com.urbanpulse.api;

import org.springframework.data.domain.Page;

import java.util.List;

/**
 * One page of a list, returned by {@code GET /api/complaints?page=..&size=..}.
 * Without {@code page} the endpoint keeps returning a plain array.
 */
public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

    public static <T> PageResponse<T> of(Page<T> page) {
        return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }
}
