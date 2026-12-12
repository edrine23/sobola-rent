package com.sobolarent.platform.web;

import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.error.CommonErrorCode;
import java.util.Set;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/**
 * Builds a {@link Pageable} from the raw {@code ?page=&size=&sort=} query parameters.
 *
 * <ul>
 *   <li>{@code page} starts at 0; {@code size} defaults to 20 and is capped at 100.
 *   <li>{@code sort} is {@code field} or {@code field,asc|desc}. Each endpoint lists the fields
 *       clients may sort by; any other field is a 400, never silently ignored.
 *   <li>An {@code id} tie-breaker is always added, so rows never jump between pages.
 * </ul>
 */
public final class PageRequests {

    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;

    private PageRequests() {}

    public static Pageable of(
            Integer page, Integer size, String sort, Set<String> allowedSortFields, String defaultSortField) {
        int pageNumber = page == null ? 0 : page;
        int pageSize = size == null ? DEFAULT_SIZE : size;
        if (pageNumber < 0) {
            throw invalid("page must be 0 or greater");
        }
        if (pageSize < 1) {
            throw invalid("size must be at least 1");
        }
        pageSize = Math.min(pageSize, MAX_SIZE);
        return PageRequest.of(pageNumber, pageSize, parseSort(sort, allowedSortFields, defaultSortField));
    }

    private static Sort parseSort(String sort, Set<String> allowedSortFields, String defaultSortField) {
        String field = defaultSortField;
        Sort.Direction direction = Sort.Direction.DESC;
        if (sort != null && !sort.isBlank()) {
            String[] parts = sort.split(",", -1);
            if (parts.length > 2) {
                throw invalid("sort must look like 'field' or 'field,asc|desc'");
            }
            field = parts[0].trim();
            direction = Sort.Direction.ASC;
            if (parts.length == 2) {
                String rawDirection = parts[1].trim();
                direction = Sort.Direction.fromOptionalString(rawDirection)
                        .orElseThrow(
                                () -> invalid("Unsupported sort direction '" + rawDirection + "'. Use asc or desc."));
            }
        }
        if (!allowedSortFields.contains(field)) {
            throw invalid("Unsupported sort field '" + field + "'. Allowed: "
                    + allowedSortFields.stream().sorted().toList());
        }
        Sort result = Sort.by(direction, field);
        if (!"id".equals(field)) {
            result = result.and(Sort.by(Sort.Direction.ASC, "id"));
        }
        return result;
    }

    private static ApiException invalid(String message) {
        return new ApiException.BadRequest(CommonErrorCode.REQUEST_INVALID, message);
    }
}
