package com.preber.erpsales.salesorder.infra.item;

import java.util.List;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * Item 부품 일괄 조회 (INT-01)
 * 서비스 디스커버리를 쓰기 전까지 주소는 erp.clients.item.url로 직접 요청
 */
@FeignClient(
        name = "erp-item",
        contextId = "item",
        url = "${erp.clients.item.url}",
        path = "/internal/v1/items",
        fallbackFactory = ItemClientFallbackFactory.class
)
public interface ItemClient {

    @PostMapping("/batch")
    ItemServiceResponse<List<ItemInfo>> getItems(@RequestBody ItemBatchRequest request);
}
