package com.preber.erpsales.salesorder.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

@Schema(description = "발주 승인 (SO-05) 요청")
public record ApproveSalesOrderRequest(
        @Schema(description = "조회한 발주의 version (다른 사용자가 먼저 바꿨으면 409 VERSION_CONFLICT)", example = "0")
        @NotNull(message = "버전을 입력해 주세요.")
        Long version
) {
}
