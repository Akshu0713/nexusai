package com.nexusai.user;

import java.util.List;
import org.springframework.data.domain.Page;

/** A stable JSON shape of our own; serialising Spring's PageImpl directly is not guaranteed to stay stable. */
public record PageResponse<T>(List<T> items, int page, int size, long totalItems, int totalPages) {

    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }
}
