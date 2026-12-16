package com.preber.erpsales.global.exception;

import static org.assertj.core.api.Assertions.assertThat;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpcommon.web.response.ErpResponse.FieldErrorResponse;
import com.preber.erpsales.salesorder.exception.ItemUnavailableException;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SalesExceptionHandlerTest {

    private final SalesExceptionHandler handler = new SalesExceptionHandler();

    @Test
    @DisplayName("ITEM_UNAVAILABLE은 400 응답에 문제 라인을 errors 배열로 담는다")
    void respondsItemUnavailableWithErrors() {
        List<FieldErrorResponse> errors = List.of(new FieldErrorResponse("lines[2].itemId", "등록되지 않은 부품입니다. (부품 ID 999)"));

        ErpResponse<Void> response = handler.handleItemUnavailable(new ItemUnavailableException(errors));

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getCode()).isEqualTo("ITEM_UNAVAILABLE");
        assertThat(response.getErrors()).isEqualTo(errors);
    }
}
