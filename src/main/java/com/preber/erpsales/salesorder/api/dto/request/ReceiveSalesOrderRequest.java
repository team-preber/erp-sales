package com.preber.erpsales.salesorder.api.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

@Schema(description = "발주 도착 확인 (SO-08) 요청")
public record ReceiveSalesOrderRequest(
        @Schema(description = "조회한 발주의 version (다른 사용자가 먼저 바꿨으면 409 VERSION_CONFLICT)", example = "1")
        @NotNull(message = "버전을 입력해 주세요.")
        Long version,

        @Schema(description = "실제 도착일 (한국 날짜 기준 승인일부터 오늘까지)", example = "2026-12-16")
        @NotNull(message = "도착일을 입력해 주세요.")
        LocalDate arrivalDate,

        @Schema(description = "도착 메모 (최대 500자)", example = "포장 일부 파손, 수량 이상 없음", nullable = true)
        @Size(max = 500, message = "도착 메모는 500자 이하여야 합니다.")
        String arrivalMemo
) {

    // 공백만 있는 메모는 null로 저장
    public ReceiveSalesOrderRequest {
        arrivalMemo = arrivalMemo == null || arrivalMemo.isBlank() ? null : arrivalMemo.strip();
    }
}
