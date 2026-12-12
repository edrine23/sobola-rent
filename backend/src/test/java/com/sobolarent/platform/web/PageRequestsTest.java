package com.sobolarent.platform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sobolarent.platform.error.ApiException;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

class PageRequestsTest {

    private static final Set<String> ALLOWED = Set.of("createdAt", "name");

    @Test
    void defaultsToTheFirstPageOf20NewestFirstWithAnIdTieBreaker() {
        Pageable pageable = PageRequests.of(null, null, null, ALLOWED, "createdAt");
        assertThat(pageable.getPageNumber()).isZero();
        assertThat(pageable.getPageSize()).isEqualTo(20);
        assertThat(pageable.getSort())
                .isEqualTo(Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.ASC, "id")));
    }

    @Test
    void capsTheSizeAt100() {
        assertThat(PageRequests.of(0, 5_000, null, ALLOWED, "createdAt").getPageSize())
                .isEqualTo(100);
    }

    @Test
    void readsFieldAndDirection() {
        assertThat(PageRequests.of(2, 10, "name,desc", ALLOWED, "createdAt").getSort())
                .isEqualTo(Sort.by(Sort.Direction.DESC, "name").and(Sort.by(Sort.Direction.ASC, "id")));
        assertThat(PageRequests.of(2, 10, "name", ALLOWED, "createdAt")
                        .getSort()
                        .getOrderFor("name"))
                .extracting(Sort.Order::getDirection)
                .isEqualTo(Sort.Direction.ASC);
    }

    @Test
    void refusesUnknownFieldsDirectionsAndNegativePages() {
        assertThatThrownBy(() -> PageRequests.of(0, 10, "passwordHash", ALLOWED, "createdAt"))
                .isInstanceOf(ApiException.BadRequest.class)
                .hasMessageContaining("Allowed: [createdAt, name]");
        assertThatThrownBy(() -> PageRequests.of(0, 10, "name,sideways", ALLOWED, "createdAt"))
                .isInstanceOf(ApiException.BadRequest.class);
        assertThatThrownBy(() -> PageRequests.of(-1, 10, null, ALLOWED, "createdAt"))
                .isInstanceOf(ApiException.BadRequest.class);
        assertThatThrownBy(() -> PageRequests.of(0, 0, null, ALLOWED, "createdAt"))
                .isInstanceOf(ApiException.BadRequest.class);
    }
}
