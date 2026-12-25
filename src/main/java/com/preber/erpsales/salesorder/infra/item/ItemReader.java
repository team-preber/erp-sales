package com.preber.erpsales.salesorder.infra.item;

import com.preber.erpsales.salesorder.exception.SalesErrorCode;
import com.preber.erpsales.salesorder.exception.SalesException;
import feign.FeignException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import java.util.Collection;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Item 부품 일괄 조회와 예외 변환만 맡는다. 업무 판단은 발주 서비스 몫
 * Item은 찾은 부품만 돌려주고 없는 ID는 결과에서 뺀다. 빠진 ID 판단도 발주 서비스가 한다.
 * - Item 장애, 타임아웃, 인증 실패, 빈 응답, 서킷 브레이커 차단: 503 ITEM_SERVICE_UNAVAILABLE
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ItemReader {

    private final ItemClient itemClient;

    public List<ItemInfo> readAll(Collection<Long> itemIds) {
        if (itemIds.isEmpty()) {
            return List.of();
        }
        try {
            ItemServiceResponse<List<ItemInfo>> response = itemClient.getItems(new ItemBatchRequest(List.copyOf(itemIds)));
            if (response == null || response.data() == null) {
                log.warn("Item 부품 조회 응답 본문 없음. itemIds={}", itemIds);
                throw new SalesException(SalesErrorCode.ITEM_SERVICE_UNAVAILABLE);
            }
            return response.data();
        } catch (FeignException exception) {
            log.warn("Item 부품 조회 실패. itemIds={}, status={}", itemIds, exception.status(), exception);
            throw new SalesException(SalesErrorCode.ITEM_SERVICE_UNAVAILABLE);
        } catch (CallNotPermittedException exception) {
            log.warn("Item 부품 조회 차단. itemIds={}, reason={}", itemIds, exception.getMessage());
            throw new SalesException(SalesErrorCode.ITEM_SERVICE_UNAVAILABLE);
        }
    }
}
