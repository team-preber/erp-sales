package com.preber.erpsales.salesorder.api.dto.request;

import com.preber.erpsales.salesorder.domain.RejectReason;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@Schema(description = "발주 반려 (SO-06) 요청")
public record RejectSalesOrderRequest(
        @Schema(description = "조회한 발주의 version (다른 사용자가 먼저 바꿨으면 409 VERSION_CONFLICT)", example = "0")
        @NotNull(message = "버전을 입력해 주세요.")
        Long version,

        @Schema(description = "사유 코드 (OUT_OF_STOCK, POLICY_VIOLATION, DUPLICATE_REQUEST, OTHER)", example = "OUT_OF_STOCK")
        @NotNull(message = "사유를 선택해 주세요.")
        RejectReason reasonCode,

        @Schema(description = "메모 (최대 500자, 사유가 OTHER면 필수)", example = "출고 창고 재고 부족", nullable = true)
        @Size(max = 500, message = "메모는 500자 이하여야 합니다.")
        String memo
) {

    // 공백만 있는 메모는 null로 저장
    public RejectSalesOrderRequest {
        memo = memo == null || memo.isBlank() ? null : memo.strip();
    }

    // 사유가 OTHER인데 메모가 없으면 서비스가 400 MEMO_REQUIRED로 거부한다.
    public boolean isMemoMissing() {
        return reasonCode == RejectReason.OTHER && memo == null;
    }
}
