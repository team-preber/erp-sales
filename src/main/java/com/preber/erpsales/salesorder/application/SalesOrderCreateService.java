package com.preber.erpsales.salesorder.application;

import com.preber.erpcommon.web.response.ErpResponse.FieldErrorResponse;
import com.preber.erpsales.global.security.SalesUser;
import com.preber.erpsales.salesorder.api.dto.request.CreateSalesOrderRequest;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.exception.ItemUnavailableException;
import com.preber.erpsales.salesorder.exception.SalesErrorCode;
import com.preber.erpsales.salesorder.exception.SalesException;
import com.preber.erpsales.salesorder.infra.inventory.InventoryWarehouse;
import com.preber.erpsales.salesorder.infra.inventory.InventoryWarehouseReader;
import com.preber.erpsales.salesorder.infra.item.ItemInfo;
import com.preber.erpsales.salesorder.infra.item.ItemReader;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 발주 요청 등록 (SO-04)
 * 입력 검증과 외부 조회(Inventory 창고, Item 부품)는 트랜잭션 밖에서 하고, 저장만 SalesOrderCreator 트랜잭션에서 한다.
 * Feign 호출 중에 DB 커넥션과 채번 행 잠금을 잡지 않기 위해서다.
 * 순서: 도착 희망일 → 행 수 → 중복 부품 → 지점 창고와 공급 창고 → 부품 → 저장
 */
@Service
@RequiredArgsConstructor
public class SalesOrderCreateService {

    // 업무 날짜는 한국 시간 기준
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Seoul");
    private static final int MAX_LINES = 50;
    private static final int MAX_ARRIVAL_DAYS = 60;
    private static final String BRANCH_TYPE = "BRANCH";
    private static final String HQ_TYPE = "HQ";

    private final InventoryWarehouseReader warehouseReader;
    private final ItemReader itemReader;
    private final SalesOrderCreator salesOrderCreator;
    private final Clock clock;

    public SalesOrder create(CreateSalesOrderRequest request, SalesUser user) {
        Instant requestedAt = clock.instant();
        validateArrivalDate(request.desiredArrivalDate(), requestedAt);
        validateLines(request.itemIds());

        InventoryWarehouse branchWarehouse = readBranchWarehouse(user.warehouseId());
        InventoryWarehouse shippingWarehouse = readShippingWarehouse(branchWarehouse.supplyWarehouseId());
        Map<Long, ItemInfo> items = readAvailableItems(request.itemIds());

        SalesOrderCreateContext context = new SalesOrderCreateContext(
                branchWarehouse, shippingWarehouse, items, user.toActor(), requestedAt);
        return salesOrderCreator.create(request, context);
    }

    // 한국 날짜 기준 내일부터 60일 이내
    private static void validateArrivalDate(LocalDate desiredArrivalDate, Instant requestedAt) {
        LocalDate today = requestedAt.atZone(BUSINESS_ZONE).toLocalDate();
        if (desiredArrivalDate.isBefore(today.plusDays(1)) || desiredArrivalDate.isAfter(today.plusDays(MAX_ARRIVAL_DAYS))) {
            throw new SalesException(SalesErrorCode.INVALID_ARRIVAL_DATE);
        }
    }

    private static void validateLines(List<Long> itemIds) {
        if (itemIds.size() > MAX_LINES) {
            throw new SalesException(SalesErrorCode.TOO_MANY_LINES);
        }
        Set<Long> uniqueItemIds = new HashSet<>(itemIds);
        if (uniqueItemIds.size() != itemIds.size()) {
            throw new SalesException(SalesErrorCode.DUPLICATE_ITEM);
        }
    }

    // 요청자 소속 지점 창고: 존재, 활성, BRANCH 유형, 담당 공급 창고 지정
    private InventoryWarehouse readBranchWarehouse(Long warehouseId) {
        if (warehouseId == null) {
            throw new SalesException(SalesErrorCode.SHIP_WAREHOUSE_NOT_MAPPED);
        }
        InventoryWarehouse warehouse = warehouseReader.read(warehouseId)
                .orElseThrow(() -> new SalesException(SalesErrorCode.SHIP_WAREHOUSE_NOT_MAPPED));
        if (!warehouse.active() || !BRANCH_TYPE.equals(warehouse.type()) || warehouse.supplyWarehouseId() == null) {
            throw new SalesException(SalesErrorCode.SHIP_WAREHOUSE_NOT_MAPPED);
        }
        return warehouse;
    }

    // 출고 창고(담당 공급 창고): 존재, 활성, HQ 유형
    private InventoryWarehouse readShippingWarehouse(Long supplyWarehouseId) {
        InventoryWarehouse warehouse = warehouseReader.read(supplyWarehouseId)
                .orElseThrow(() -> new SalesException(SalesErrorCode.SHIP_WAREHOUSE_NOT_MAPPED));
        if (!warehouse.active() || !HQ_TYPE.equals(warehouse.type())) {
            throw new SalesException(SalesErrorCode.SHIP_WAREHOUSE_NOT_MAPPED);
        }
        return warehouse;
    }

    // 미등록, 비활성 부품을 요청 라인 순서대로 모아 한 번에 알려준다.
    private Map<Long, ItemInfo> readAvailableItems(List<Long> itemIds) {
        Map<Long, ItemInfo> items = itemReader.readAll(itemIds).stream()
                .collect(Collectors.toMap(ItemInfo::id, Function.identity()));
        List<FieldErrorResponse> errors = new ArrayList<>();
        for (int index = 0; index < itemIds.size(); index++) {
            Long itemId = itemIds.get(index);
            ItemInfo item = items.get(itemId);
            String field = "lines[" + index + "].itemId";
            if (item == null) {
                errors.add(new FieldErrorResponse(field, "등록되지 않은 부품입니다. (부품 ID " + itemId + ")"));
            } else if (!item.active()) {
                errors.add(new FieldErrorResponse(field, "사용 중지된 부품입니다. (" + item.sku() + " " + item.name() + ")"));
            }
        }
        if (!errors.isEmpty()) {
            throw new ItemUnavailableException(errors);
        }
        return items;
    }
}
