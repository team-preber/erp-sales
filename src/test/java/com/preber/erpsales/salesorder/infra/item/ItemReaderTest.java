package com.preber.erpsales.salesorder.infra.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;

import com.preber.erpsales.salesorder.exception.SalesErrorCode;
import com.preber.erpsales.salesorder.exception.SalesException;
import feign.FeignException;
import feign.Request;
import feign.Request.HttpMethod;
import feign.Response;
import feign.RetryableException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ItemReaderTest {

    private static final List<Long> ITEM_IDS = List.of(214L, 215L);
    private static final ItemBatchRequest BATCH_REQUEST = new ItemBatchRequest(ITEM_IDS);
    private static final Request REQUEST = Request.create(
            HttpMethod.POST, "/internal/v1/items/batch", Map.of(), null, StandardCharsets.UTF_8, null);

    @Mock
    private ItemClient itemClient;

    @InjectMocks
    private ItemReader reader;

    private void givenItemStatus(int status) {
        Response response = Response.builder()
                .status(status)
                .reason("error")
                .request(REQUEST)
                .headers(Map.of())
                .build();
        given(itemClient.getItems(BATCH_REQUEST))
                .willThrow(FeignException.errorStatus("ItemClient#getItems", response));
    }

    private static void assertErrorCode(Throwable thrown, SalesErrorCode errorCode) {
        assertThat(thrown).isInstanceOfSatisfying(SalesException.class,
                exception -> assertThat(exception.getErrorCode()).isEqualTo(errorCode));
    }

    @Test
    @DisplayName("Item이 돌려준 부품을 판단 없이 그대로 돌려준다 (비활성, 빠진 ID 포함)")
    void returnsItemsAsIs() {
        List<ItemInfo> items = List.of(new ItemInfo(214L, "EN-FLT-001", "오일필터", "EA", 12000L, false));
        given(itemClient.getItems(BATCH_REQUEST)).willReturn(new ItemServiceResponse<>(200, "OK", items));

        assertThat(reader.readAll(ITEM_IDS)).isEqualTo(items);
    }

    @Test
    @DisplayName("ID 목록이 비어 있으면 Item을 부르지 않고 빈 목록")
    void skipsCallWhenEmpty() {
        assertThat(reader.readAll(List.of())).isEmpty();
        then(itemClient).should(never()).getItems(any());
    }

    @ParameterizedTest(name = "Item {0}")
    @ValueSource(ints = {400, 500, 503, 401, 403})
    @DisplayName("Item 오류 응답이면 ITEM_SERVICE_UNAVAILABLE")
    void failsWhenItemErrors(int status) {
        givenItemStatus(status);

        assertErrorCode(catchThrowable(() -> reader.readAll(ITEM_IDS)), SalesErrorCode.ITEM_SERVICE_UNAVAILABLE);
    }

    @Test
    @DisplayName("연결 실패, 타임아웃이면 ITEM_SERVICE_UNAVAILABLE")
    void failsWhenItemUnreachable() {
        given(itemClient.getItems(BATCH_REQUEST))
                .willThrow(new RetryableException(-1, "Read timed out", HttpMethod.POST, (Long) null, REQUEST));

        assertErrorCode(catchThrowable(() -> reader.readAll(ITEM_IDS)), SalesErrorCode.ITEM_SERVICE_UNAVAILABLE);
    }

    @Test
    @DisplayName("응답 본문에 data가 없으면 ITEM_SERVICE_UNAVAILABLE")
    void failsWhenBodyIsEmpty() {
        given(itemClient.getItems(BATCH_REQUEST)).willReturn(new ItemServiceResponse<>(200, "OK", null));

        assertErrorCode(catchThrowable(() -> reader.readAll(ITEM_IDS)), SalesErrorCode.ITEM_SERVICE_UNAVAILABLE);
    }
}
