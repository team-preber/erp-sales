package com.preber.erpsales.salesorder.infra.inventory;

import com.preber.erpsales.salesorder.exception.SalesErrorCode;
import com.preber.erpsales.salesorder.exception.SalesException;
import feign.FeignException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Inventory 창고 조회와 예외 변환만 맡는다. 업무 판단은 발주 서비스 몫
 * - 없는 창고(404, 400): Optional.empty()
 * - Inventory 장애, 타임아웃, 인증 실패, 빈 응답, 서킷 브레이커 차단: 503 INVENTORY_SERVICE_UNAVAILABLE
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class InventoryWarehouseReader {

    private final InventoryWarehouseClient inventoryWarehouseClient;

    public Optional<InventoryWarehouse> read(Long warehouseId) {
        try {
            InventoryResponse<InventoryWarehouse> response = inventoryWarehouseClient.getWarehouse(warehouseId);
            if (response == null || response.data() == null) {
                log.warn("Inventory 창고 조회 응답 본문 없음. warehouseId={}", warehouseId);
                throw new SalesException(SalesErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
            }
            return Optional.of(response.data());
        } catch (FeignException exception) {
            if (isNotFound(exception)) {
                return Optional.empty();
            }
            log.warn("Inventory 창고 조회 실패. warehouseId={}, status={}", warehouseId, exception.status(), exception);
            throw new SalesException(SalesErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
        } catch (CallNotPermittedException exception) {
            log.warn("Inventory 창고 조회 차단. warehouseId={}, reason={}", warehouseId, exception.getMessage());
            throw new SalesException(SalesErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
        }
    }

    // 404 창고 없음. 400(숫자가 아닌 ID 등)도 없는 창고로 본다.
    private static boolean isNotFound(FeignException exception) {
        return exception.status() == HttpStatus.NOT_FOUND.value()
                || exception.status() == HttpStatus.BAD_REQUEST.value();
    }
}
