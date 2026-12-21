package com.preber.erpsales.salesorder.infra.inventory;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.preber.erpcommon.web.response.ErpResponse.FieldErrorResponse;
import java.util.List;

/**
 * Inventory 실패 응답 중 이 서비스가 읽는 부분 (공통 ErpResponse 실패 형태)
 * 공통 응답에 필드가 늘어도 읽을 수 있게 모르는 필드는 무시한다.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record InventoryErrorResponse(
        int status,
        String code,
        String message,
        List<FieldErrorResponse> errors
) {
}
