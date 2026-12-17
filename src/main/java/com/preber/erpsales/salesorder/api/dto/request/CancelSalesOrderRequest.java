package com.preber.erpsales.salesorder.api.dto.request;

import com.preber.erpsales.salesorder.domain.CancelReason;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@Schema(description = "발주 요청 취소 (SO-07) 요청")
public record CancelSalesOrderRequest(
        @Schema(description = "조회한 발주의 version (다른 사용자가 먼저 바꿨으면 409 VERSION_CONFLICT)", example = "0")
        @NotNull(message = "버전을 입력해 주세요.")
        Long version,

        @Schema(description = "사유 코드 (BRANCH_WITHDRAWN, INPUT_ERROR, DUPLICATE_REQUEST, STOCK_UNAVAILABLE, OTHER)", example = "BRANCH_WITHDRAWN")
        @NotNull(message = "사유를 선택해 주세요.")
        CancelReason reasonCode,

        @Schema(description = "메모 (최대 500자, 사유가 OTHER면 필수)", example = "지점 사정으로 철회", nullable = true)
        @Size(max = 500, message = "메모는 500자 이하여야 합니다.")
        String memo
) {

    // 공백만 있는 메모는 null로 저장
    public CancelSalesOrderRequest {
        memo = memo == null || memo.isBlank() ? null : memo.strip();
    }

    // 사유가 OTHER인데 메모가 없으면 서비스가 400 MEMO_REQUIRED로 거부한다.
    public boolean isMemoMissing() {
        return reasonCode == CancelReason.OTHER && memo == null;
    }
}
