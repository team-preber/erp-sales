package com.preber.erpsales.salesorder.application;

import com.preber.erpsales.salesorder.domain.Actor;
import com.preber.erpsales.salesorder.infra.inventory.InventoryWarehouse;
import com.preber.erpsales.salesorder.infra.item.ItemInfo;
import java.time.Instant;
import java.util.Map;

/**
 * 발주 요청 등록에 필요한, 트랜잭션 밖에서 검증을 마친 값
 * branchWarehouse: 요청 지점 창고 (수신 창고), shippingWarehouse: 지점 창고의 담당 공급 창고 (출고 창고)
 * items: 부품 ID별 Item 조회 결과 (모두 활성)
 */
public record SalesOrderCreateContext(
        InventoryWarehouse branchWarehouse,
        InventoryWarehouse shippingWarehouse,
        Map<Long, ItemInfo> items,
        Actor requester,
        Instant requestedAt
) {
}
