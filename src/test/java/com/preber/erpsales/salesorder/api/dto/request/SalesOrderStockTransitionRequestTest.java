package com.preber.erpsales.salesorder.api.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.time.LocalDate;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 승인(SO-05), 도착 확인(SO-08) 요청 본문 검증
 */
class SalesOrderStockTransitionRequestTest {

    private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
    private static final Validator VALIDATOR = FACTORY.getValidator();
    private static final LocalDate ARRIVAL_DATE = LocalDate.of(2026, 12, 16);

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
    @DisplayName("승인은 version이 필수")
    void approveRequiresVersion() {
        assertThat(invalidFields(new ApproveSalesOrderRequest(null))).containsExactly("version");
        assertThat(invalidFields(new ApproveSalesOrderRequest(0L))).isEmpty();
    }

    @Test
    @DisplayName("도착 확인은 version과 도착일이 필수이고 메모는 없어도 된다")
    void receiveRequiresVersionAndArrivalDate() {
        assertThat(invalidFields(new ReceiveSalesOrderRequest(null, null, null)))
                .containsExactlyInAnyOrder("version", "arrivalDate");
        assertThat(invalidFields(new ReceiveSalesOrderRequest(1L, ARRIVAL_DATE, null))).isEmpty();
    }

    @Test
    @DisplayName("도착 메모는 500자까지 허용하고 501자면 검증 오류")
    void limitsArrivalMemo() {
        assertThat(invalidFields(new ReceiveSalesOrderRequest(1L, ARRIVAL_DATE, "가".repeat(500)))).isEmpty();
        assertThat(invalidFields(new ReceiveSalesOrderRequest(1L, ARRIVAL_DATE, "가".repeat(501))))
                .containsExactly("arrivalMemo");
    }

    @Test
    @DisplayName("공백만 있는 도착 메모는 null, 앞뒤 공백은 제거한다")
    void normalizesArrivalMemo() {
        assertThat(new ReceiveSalesOrderRequest(1L, ARRIVAL_DATE, "  ").arrivalMemo()).isNull();
        assertThat(new ReceiveSalesOrderRequest(1L, ARRIVAL_DATE, " 수량 이상 없음 ").arrivalMemo())
                .isEqualTo("수량 이상 없음");
    }
}
