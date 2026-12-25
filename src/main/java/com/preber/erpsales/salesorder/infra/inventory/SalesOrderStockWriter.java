package com.preber.erpsales.salesorder.infra.inventory;

import com.preber.erpcommon.web.response.ErpResponse.FieldErrorResponse;
import com.preber.erpsales.salesorder.exception.InsufficientStockException;
import com.preber.erpsales.salesorder.exception.SalesErrorCode;
import com.preber.erpsales.salesorder.exception.SalesException;
import feign.FeignException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import java.util.List;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Inventory 판매 주문 재고 반영 호출과 예외 변환. 업무 판단은 발주 서비스 몫
 * - 재고 부족(409, INSUFFICIENT_STOCK_CODE): 409 INSUFFICIENT_STOCK, Inventory의 errors를 그대로 담는다.
 * - 그 밖의 4xx, 5xx, 타임아웃, 빈 응답, 요청과 다른 결과, 서킷 브레이커 차단: 503 INVENTORY_SERVICE_UNAVAILABLE
 *   4xx는 업무 의미가 있을 수 있어(창고 비활성, 이미 반영된 내용과 다름 등) Inventory 코드를 로그에 남긴다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SalesOrderStockWriter {

    // Inventory 확정 전 가정: 재고 부족 응답 코드
    static final String INSUFFICIENT_STOCK_CODE = "STOCK_INSUFFICIENT";

    private final SalesOrderStockClient salesOrderStockClient;
    private final JsonMapper jsonMapper;

    public SalesOrderStockResponse ship(SalesOrderStockRequest request) {
        return apply("출고", request, salesOrderStockClient::ship);
    }

    public SalesOrderStockResponse receive(SalesOrderStockRequest request) {
        return apply("입고", request, salesOrderStockClient::receive);
    }

    private SalesOrderStockResponse apply(String kind, SalesOrderStockRequest request,
                                          Function<SalesOrderStockRequest, InventoryResponse<SalesOrderStockResponse>> call) {
        InventoryResponse<SalesOrderStockResponse> response;
        try {
            response = call.apply(request);
        } catch (FeignException exception) {
            throw translate(kind, request, exception);
        } catch (CallNotPermittedException exception) {
            log.warn("Inventory 재고 {} 차단. salesOrderId={}, reason={}",
                    kind, request.salesOrderId(), exception.getMessage());
            throw new SalesException(SalesErrorCode.STOCK_SERVICE_UNAVAILABLE);
        }
        SalesOrderStockResponse result = response == null ? null : response.data();
        if (result == null || !result.matches(request)) {
            log.error("Inventory 재고 {} 응답이 요청과 다름. salesOrderId={}, response={}", kind, request.salesOrderId(), result);
            throw new SalesException(SalesErrorCode.STOCK_SERVICE_UNAVAILABLE);
        }
        return result;
    }

    private SalesException translate(String kind, SalesOrderStockRequest request, FeignException exception) {
        InventoryErrorResponse error = readError(exception);
        String code = error == null ? null : error.code();
        if (exception.status() == HttpStatus.CONFLICT.value() && INSUFFICIENT_STOCK_CODE.equals(code)) {
            log.info("Inventory 재고 {} 재고 부족. salesOrderId={}", kind, request.salesOrderId());
            List<FieldErrorResponse> errors =
                    error.errors() == null ? List.of() : error.errors();
            return new InsufficientStockException(errors);
        }
        if (isClientError(exception)) {
            log.warn("Inventory 재고 {} 거부. salesOrderId={}, status={}, code={}",
                    kind, request.salesOrderId(), exception.status(), code);
        } else {
            log.warn("Inventory 재고 {} 실패. salesOrderId={}, status={}",
                    kind, request.salesOrderId(), exception.status(), exception);
        }
        return new SalesException(SalesErrorCode.STOCK_SERVICE_UNAVAILABLE);
    }

    private static boolean isClientError(FeignException exception) {
        return exception.status() >= 400 && exception.status() < 500;
    }

    // 본문이 없거나 공통 응답 형태가 아니면 null
    private InventoryErrorResponse readError(FeignException exception) {
        String body = exception.contentUTF8();
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            return jsonMapper.readValue(body, InventoryErrorResponse.class);
        } catch (JacksonException parseFailure) {
            return null;
        }
    }
}
