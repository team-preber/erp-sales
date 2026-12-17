package com.preber.erpsales.salesorder.api.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import com.preber.erpsales.salesorder.domain.CancelReason;
import com.preber.erpsales.salesorder.domain.RejectReason;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 반려(SO-06), 취소(SO-07) 요청 본문 검증
 */
class SalesOrderDecisionRequestTest {

    private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
    private static final Validator VALIDATOR = FACTORY.getValidator();

    @AfterAll
    static void closeFactory() {
        FACTORY.close();
    }

    private static Set<String> invalidFields(Object request) {
        Set<ConstraintViolation<Object>> violations = VALIDATOR.validate(request);
        return violations.stream()
                .map(violation -> violation.getPropertyPath().toString())
                .collect(Collectors.toSet());
    }

    @Test
    @DisplayName("version과 사유 코드가 없으면 검증 오류")
    void requiresVersionAndReason() {
        assertThat(invalidFields(new RejectSalesOrderRequest(null, null, null)))
                .containsExactlyInAnyOrder("version", "reasonCode");
        assertThat(invalidFields(new CancelSalesOrderRequest(null, null, null)))
                .containsExactlyInAnyOrder("version", "reasonCode");
    }

    @Test
    @DisplayName("메모는 500자까지 허용하고 501자면 검증 오류")
    void limitsMemoLength() {
        assertThat(invalidFields(new RejectSalesOrderRequest(0L, RejectReason.OTHER, "가".repeat(500)))).isEmpty();
        assertThat(invalidFields(new CancelSalesOrderRequest(0L, CancelReason.OTHER, "가".repeat(501))))
                .containsExactly("memo");
    }

    @Test
    @DisplayName("공백만 있는 메모는 null, 앞뒤 공백은 제거한다")
    void normalizesMemo() {
        assertThat(new RejectSalesOrderRequest(0L, RejectReason.OUT_OF_STOCK, "   ").memo()).isNull();
        assertThat(new CancelSalesOrderRequest(0L, CancelReason.INPUT_ERROR, "  수량 오입력 ").memo())
                .isEqualTo("수량 오입력");
    }

    @Test
    @DisplayName("사유가 OTHER이고 메모가 없거나 공백이면 메모 누락")
    void detectsMissingMemoForOther() {
        assertThat(new RejectSalesOrderRequest(0L, RejectReason.OTHER, null).isMemoMissing()).isTrue();
        assertThat(new RejectSalesOrderRequest(0L, RejectReason.OTHER, " ").isMemoMissing()).isTrue();
        assertThat(new CancelSalesOrderRequest(0L, CancelReason.OTHER, null).isMemoMissing()).isTrue();
        assertThat(new CancelSalesOrderRequest(0L, CancelReason.OTHER, "사유").isMemoMissing()).isFalse();
    }

    @Test
    @DisplayName("OTHER가 아니면 메모 없이도 된다")
    void allowsNoMemoForOtherReasons() {
        assertThat(new RejectSalesOrderRequest(0L, RejectReason.DUPLICATE_REQUEST, null).isMemoMissing()).isFalse();
        assertThat(new CancelSalesOrderRequest(0L, CancelReason.DUPLICATE_REQUEST, null).isMemoMissing()).isFalse();
    }
}
