package com.preber.erpsales.salesorder.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

@Schema(description = "처리 대기 발주 조회 조건 (DA-02)")
public record PendingSalesOrderSearchRequest(
        @Schema(description = "처리 대기 탭 (REQUESTED, OVERDUE, 생략 시 REQUESTED)", example = "REQUESTED")
        PendingSalesOrderType type,

        @Schema(description = "페이지 번호 (0부터 시작, 생략 시 0)", example = "0")
        @PositiveOrZero(message = "페이지 번호는 0 이상이어야 합니다.")
        Integer page,

        @Schema(description = "페이지 크기 (1~50, 생략 시 10)", example = "10")
        @Positive(message = "페이지 크기는 1 이상이어야 합니다.")
        @Max(value = 50, message = "페이지 크기는 50 이하여야 합니다.")
        Integer size
) {
}
