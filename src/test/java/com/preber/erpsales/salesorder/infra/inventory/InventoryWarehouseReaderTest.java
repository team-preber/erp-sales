package com.preber.erpsales.salesorder.infra.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.BDDMockito.given;

import com.preber.erpsales.salesorder.exception.SalesErrorCode;
import com.preber.erpsales.salesorder.exception.SalesException;
import feign.FeignException;
import feign.Request;
import feign.Request.HttpMethod;
import feign.Response;
import feign.RetryableException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class InventoryWarehouseReaderTest {

    private static final Long WAREHOUSE_ID = 102L;
    private static final Request REQUEST = Request.create(
            HttpMethod.GET, "/api/v1/warehouses/102", Map.of(), null, StandardCharsets.UTF_8, null);
    private static final InventoryWarehouse BRANCH =
            new InventoryWarehouse(WAREHOUSE_ID, "강남 지점", "BRANCH", 1L, "서울 창고", true);

    @Mock
    private InventoryWarehouseClient inventoryWarehouseClient;

    @InjectMocks
    private InventoryWarehouseReader reader;

    private void givenInventoryStatus(int status) {
        Response response = Response.builder()
                .status(status)
                .reason("error")
                .request(REQUEST)
                .headers(Map.of())
                .build();
        given(inventoryWarehouseClient.getWarehouse(WAREHOUSE_ID))
                .willThrow(FeignException.errorStatus("InventoryWarehouseClient#getWarehouse", response));
    }

    private static void assertErrorCode(Throwable thrown, SalesErrorCode errorCode) {
        assertThat(thrown).isInstanceOfSatisfying(SalesException.class,
                exception -> assertThat(exception.getErrorCode()).isEqualTo(errorCode));
    }

    @Test
    @DisplayName("창고가 있으면 창고 정보를 그대로 돌려준다")
    void returnsWarehouse() {
        given(inventoryWarehouseClient.getWarehouse(WAREHOUSE_ID)).willReturn(new InventoryResponse<>(200, "OK", BRANCH));

        Optional<InventoryWarehouse> warehouse = reader.read(WAREHOUSE_ID);

        assertThat(warehouse).contains(BRANCH);
    }

    @Test
    @DisplayName("비활성 창고도 판단 없이 그대로 돌려준다")
    void returnsInactiveWarehouseAsIs() {
        InventoryWarehouse inactive = new InventoryWarehouse(WAREHOUSE_ID, "강남 지점", "BRANCH", 1L, "서울 창고", false);
        given(inventoryWarehouseClient.getWarehouse(WAREHOUSE_ID)).willReturn(new InventoryResponse<>(200, "OK", inactive));

        assertThat(reader.read(WAREHOUSE_ID)).contains(inactive);
    }

    @ParameterizedTest(name = "Inventory {0}")
    @ValueSource(ints = {404, 400})
    @DisplayName("Inventory가 창고 없음(404, 400)이면 빈 결과")
    void returnsEmptyWhenNotFound(int status) {
        givenInventoryStatus(status);

        assertThat(reader.read(WAREHOUSE_ID)).isEmpty();
    }

    @ParameterizedTest(name = "Inventory {0}")
    @ValueSource(ints = {500, 503, 401, 403})
    @DisplayName("Inventory 장애, 인증 실패면 INVENTORY_SERVICE_UNAVAILABLE")
    void failsWhenInventoryErrors(int status) {
        givenInventoryStatus(status);

        assertErrorCode(catchThrowable(() -> reader.read(WAREHOUSE_ID)), SalesErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
    }

    @Test
    @DisplayName("연결 실패, 타임아웃이면 INVENTORY_SERVICE_UNAVAILABLE")
    void failsWhenInventoryUnreachable() {
        given(inventoryWarehouseClient.getWarehouse(WAREHOUSE_ID))
                .willThrow(new RetryableException(-1, "Read timed out", HttpMethod.GET, (Long) null, REQUEST));

        assertErrorCode(catchThrowable(() -> reader.read(WAREHOUSE_ID)), SalesErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
    }

    @Test
    @DisplayName("응답 본문에 data가 없으면 INVENTORY_SERVICE_UNAVAILABLE")
    void failsWhenBodyIsEmpty() {
        given(inventoryWarehouseClient.getWarehouse(WAREHOUSE_ID)).willReturn(new InventoryResponse<>(200, "OK", null));

        assertErrorCode(catchThrowable(() -> reader.read(WAREHOUSE_ID)), SalesErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
    }
}
