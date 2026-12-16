package com.pms.platform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

class PaginationUnitTest {

    record Row(String code, int qty) {}

    @Test
    void pagedSlicesSetsTotalCountAndClampsSize() {
        List<Row> rows = List.of(new Row("B", 2), new Row("A", 1), new Row("C", 3));
        ResponseEntity<List<Row>> res = Pagination.paged(
                rows, 1, 2, List.of("code,asc"),
                Map.of("code", Comparator.comparing(Row::code)));

        assertThat(res.getHeaders().getFirst(Pagination.HEADER_TOTAL_COUNT)).isEqualTo("3");
        assertThat(res.getBody()).containsExactly(new Row("C", 3));
        assertThat(Pagination.clampSize(500)).isEqualTo(Pagination.MAX_SIZE);
        assertThat(Pagination.clampSize(0)).isEqualTo(1);
    }

    @Test
    void keysetSetsNextCursorOnlyWhenMoreRowsExist() {
        List<Row> plusOne = List.of(new Row("A", 1), new Row("B", 2), new Row("C", 3));
        ResponseEntity<List<Row>> res = Pagination.keyset(plusOne, 2, Row::code);

        assertThat(res.getBody()).hasSize(2);
        assertThat(res.getHeaders().getFirst(Pagination.HEADER_NEXT_CURSOR)).isEqualTo("B");

        ResponseEntity<List<Row>> last = Pagination.keyset(List.of(new Row("C", 3)), 2, Row::code);
        assertThat(last.getBody()).hasSize(1);
        assertThat(last.getHeaders().getFirst(Pagination.HEADER_NEXT_CURSOR)).isNull();
    }

    @Test
    void rejectsUnsupportedSortField() {
        assertThatThrownBy(() -> Pagination.buildComparator(
                List.of("secret,desc"), Map.of("code", Comparator.comparing(Row::code))))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
