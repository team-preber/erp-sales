package com.preber.erpsales.salesorder.api.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import com.preber.erpsales.salesorder.api.dto.request.CreateSalesOrderRequest.Line;
import com.preber.erpsales.salesorder.domain.Urgency;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CreateSalesOrderRequestTest {

    private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
    private static final Validator VALIDATOR = FACTORY.getValidator();
    private static final LocalDate ARRIVAL = LocalDate.of(2026, 12, 20);

    @AfterAll
    static void close() {
        FACTORY.close();
    }

    private static Set<String> invalidFields(CreateSalesOrderRequest request) {
        Set<ConstraintViolation<CreateSalesOrderRequest>> violations = VALIDATOR.validate(request);
        return violations.stream().map(violation -> violation.getPropertyPath().toString())
                .collect(Collectors.toSet());
    }

    @Test
    @DisplayName("올바른 요청은 검증 오류가 없다")
    void acceptsValidRequest() {
        CreateSalesOrderRequest request = new CreateSalesOrderRequest(ARRIVAL, "메모", List.of(new Line(214L, 1L, null)));

        assertThat(invalidFields(request)).isEmpty();
    }

    @Test
    @DisplayName("긴급도를 보내지 않으면 NORMAL, 빈 메모는 null이 된다")
    void appliesDefaults() {
        CreateSalesOrderRequest request = new CreateSalesOrderRequest(ARRIVAL, "  ", List.of(new Line(214L, 1L, null)));

        assertThat(request.lines().get(0).urgency()).isEqualTo(Urgency.NORMAL);
        assertThat(request.requestMemo()).isNull();
    }

    @Test
    @DisplayName("도착 희망일과 품목이 없으면 검증 오류")
    void rejectsMissingValues() {
        CreateSalesOrderRequest request = new CreateSalesOrderRequest(null, null, List.of());

        assertThat(invalidFields(request)).containsExactlyInAnyOrder("desiredArrivalDate", "lines");
    }

    @Test
    @DisplayName("메모가 500자를 넘으면 검증 오류")
    void rejectsLongMemo() {
        CreateSalesOrderRequest request = new CreateSalesOrderRequest(
                ARRIVAL, "가".repeat(501), List.of(new Line(214L, 1L, null)));

        assertThat(invalidFields(request)).containsExactly("requestMemo");
    }

    @Test
    @DisplayName("부품 ID가 없거나 수량이 1보다 작으면 해당 라인에 검증 오류")
    void rejectsInvalidLine() {
        CreateSalesOrderRequest request = new CreateSalesOrderRequest(
                ARRIVAL, null, List.of(new Line(null, 1L, null), new Line(215L, 0L, null)));

        assertThat(invalidFields(request)).containsExactlyInAnyOrder("lines[0].itemId", "lines[1].quantity");
    }

    @Test
    @DisplayName("51행은 bean validation에서 막지 않는다 (서비스가 TOO_MANY_LINES로 응답)")
    void leavesLineCountToService() {
        List<Line> lines = new ArrayList<>();
        for (long itemId = 1; itemId <= 51; itemId++) {
            lines.add(new Line(itemId, 1L, null));
        }

        assertThat(invalidFields(new CreateSalesOrderRequest(ARRIVAL, null, lines))).isEmpty();
    }
}
