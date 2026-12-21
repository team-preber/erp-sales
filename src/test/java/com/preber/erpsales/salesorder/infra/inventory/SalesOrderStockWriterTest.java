package com.preber.erpsales.salesorder.infra.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.BDDMockito.given;

import com.preber.erpcommon.web.response.ErpResponse.FieldErrorResponse;
import com.preber.erpsales.salesorder.exception.InsufficientStockException;
import com.preber.erpsales.salesorder.exception.SalesErrorCode;
import com.preber.erpsales.salesorder.exception.SalesException;
import feign.FeignException;
import feign.Request;
import feign.Request.HttpMethod;
import feign.Response;
import feign.RetryableException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class SalesOrderStockWriterTest {

    private static final Request REQUEST = Request.create(
            HttpMethod.POST, "/internal/v1/stock-movements/sales-order-shipments", Map.of(), null,
            StandardCharsets.UTF_8, null);
    private static final SalesOrderStockRequest STOCK_REQUEST = new SalesOrderStockRequest(
            7L, "SO-2026-0001", 1L, 10L, null,
            List.of(new SalesOrderStockRequest.Line(1, 100L, 3L), new SalesOrderStockRequest.Line(2, 101L, 5L)));

    @Mock
    private SalesOrderStockClient client;

    private SalesOrderStockWriter writer;

    @BeforeEach
    void setUp() {
        writer = new SalesOrderStockWriter(client, JsonMapper.builder().build());
    }

    private static InventoryResponse<SalesOrderStockResponse> applied(Long salesOrderId,
                                                                      List<SalesOrderStockResponse.Movement> movements) {
        return new InventoryResponse<>(200, "OK", new SalesOrderStockResponse(
                salesOrderId, "SO-2026-0001", 1L, Instant.parse("2026-12-16T03:00:00Z"), movements));
    }

    private static SalesOrderStockResponse.Movement movement(int lineNumber, Long itemId, long delta) {
        return new SalesOrderStockResponse.Movement(lineNumber, itemId, delta, 50L, 50L + delta);
    }

    private static FeignException inventoryError(int status, String body) {
        Response.Builder response = Response.builder()
                .status(status)
                .reason("error")
                .request(REQUEST)
                .headers(Map.of());
        if (body != null) {
            response.body(body, StandardCharsets.UTF_8);
        }
        return FeignException.errorStatus("SalesOrderStockClient#ship", response.build());
    }

    private static void assertErrorCode(Throwable thrown, SalesErrorCode errorCode) {
        assertThat(thrown).isInstanceOfSatisfying(SalesException.class,
                exception -> assertThat(exception.getErrorCode()).isEqualTo(errorCode));
    }

    @Test
    @DisplayName("출고 결과가 요청한 주문과 라인이면 그대로 돌려준다")
    void returnsShipment() {
        InventoryResponse<SalesOrderStockResponse> response =
                applied(7L, List.of(movement(2, 101L, -5), movement(1, 100L, -3)));
        given(client.ship(STOCK_REQUEST)).willReturn(response);

        assertThat(writer.ship(STOCK_REQUEST)).isEqualTo(response.data());
    }

    @Test
    @DisplayName("입고는 입고 경로를 부른다")
    void callsReceipt() {
        InventoryResponse<SalesOrderStockResponse> response =
                applied(7L, List.of(movement(1, 100L, 3), movement(2, 101L, 5)));
        given(client.receive(STOCK_REQUEST)).willReturn(response);

        assertThat(writer.receive(STOCK_REQUEST)).isEqualTo(response.data());
    }

    @Test
    @DisplayName("다른 주문, 빠진 라인, 다른 부품, 빈 응답이면 503")
    void rejectsMismatchedResult() {
        List<InventoryResponse<SalesOrderStockResponse>> mismatches = List.of(
                applied(8L, List.of(movement(1, 100L, -3), movement(2, 101L, -5))),
                applied(7L, List.of(movement(1, 100L, -3))),
                applied(7L, List.of(movement(1, 100L, -3), movement(2, 999L, -5))),
                new InventoryResponse<>(200, "OK", null));
        for (InventoryResponse<SalesOrderStockResponse> mismatch : mismatches) {
            given(client.ship(STOCK_REQUEST)).willReturn(mismatch);

            assertErrorCode(catchThrowable(() -> writer.ship(STOCK_REQUEST)), SalesErrorCode.STOCK_SERVICE_UNAVAILABLE);
        }
    }

    @Test
    @DisplayName("재고 부족(409 STOCK_INSUFFICIENT)이면 409 INSUFFICIENT_STOCK과 Inventory의 errors를 그대로 담는다")
    void translatesInsufficientStock() {
        given(client.ship(STOCK_REQUEST)).willThrow(inventoryError(409, """
                {"status":409,"code":"STOCK_INSUFFICIENT","message":"재고가 부족합니다.","data":null,
                 "errors":[{"field":"lines[1].quantity","reason":"현재고 2, 요청 5"}]}
                """));

        assertThatThrownBy(() -> writer.ship(STOCK_REQUEST))
                .isInstanceOfSatisfying(InsufficientStockException.class, exception -> {
                    assertThat(exception.getErrorCode()).isEqualTo(SalesErrorCode.INSUFFICIENT_STOCK);
                    assertThat(exception.getErrors())
                            .containsExactly(new FieldErrorResponse("lines[1].quantity", "현재고 2, 요청 5"));
                });
    }

    @Test
    @DisplayName("재고 부족인데 errors가 없으면 빈 목록으로 409 INSUFFICIENT_STOCK")
    void translatesInsufficientStockWithoutErrors() {
        given(client.ship(STOCK_REQUEST)).willThrow(inventoryError(409, """
                {"status":409,"code":"STOCK_INSUFFICIENT","message":"재고가 부족합니다."}
                """));

        assertThatThrownBy(() -> writer.ship(STOCK_REQUEST))
                .isInstanceOfSatisfying(InsufficientStockException.class,
                        exception -> assertThat(exception.getErrors()).isEmpty());
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({
            "409, PURCHASE_RECEIPT_MISMATCH",
            "409, STOCK_WAREHOUSE_INACTIVE",
            "404, WAREHOUSE_NOT_FOUND",
            "400, INVALID_INPUT_VALUE",
            "403, ACCESS_DENIED",
            "500, INTERNAL_SERVER_ERROR",
            "503, ITEM_SERVICE_UNAVAILABLE"
    })
    @DisplayName("재고 부족이 아닌 Inventory 오류는 503 INVENTORY_SERVICE_UNAVAILABLE")
    void translatesOtherErrors(int status, String code) {
        given(client.ship(STOCK_REQUEST)).willThrow(inventoryError(status,
                "{\"status\":" + status + ",\"code\":\"" + code + "\",\"message\":\"오류\"}"));

        assertErrorCode(catchThrowable(() -> writer.ship(STOCK_REQUEST)), SalesErrorCode.STOCK_SERVICE_UNAVAILABLE);
    }

    @ParameterizedTest(name = "본문 {0}")
    @ValueSource(strings = {"", "<html>gateway error</html>"})
    @DisplayName("409라도 본문이 없거나 JSON이 아니면 재고 부족으로 보지 않고 503")
    void treatsUnreadableConflictAsUnavailable(String body) {
        given(client.ship(STOCK_REQUEST)).willThrow(inventoryError(409, body));

        assertErrorCode(catchThrowable(() -> writer.ship(STOCK_REQUEST)), SalesErrorCode.STOCK_SERVICE_UNAVAILABLE);
    }

    @Test
    @DisplayName("타임아웃(재시도 가능 예외)이면 503")
    void translatesTimeout() {
        given(client.ship(STOCK_REQUEST)).willThrow(new RetryableException(
                -1, "Read timed out", HttpMethod.POST, (Long) null, REQUEST));

        assertErrorCode(catchThrowable(() -> writer.ship(STOCK_REQUEST)), SalesErrorCode.STOCK_SERVICE_UNAVAILABLE);
    }
}
