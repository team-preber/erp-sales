package com.preber.erpsales.salesorder.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.preber.erpcommon.querydsl.autoconfigure.ErpQuerydslAutoConfiguration;
import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpsales.global.config.JpaAuditingConfig;
import com.preber.erpsales.salesorder.api.dto.request.CreateSalesOrderRequest;
import com.preber.erpsales.salesorder.api.dto.request.CreateSalesOrderRequest.Line;
import com.preber.erpsales.salesorder.domain.Actor;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderAction;
import com.preber.erpsales.salesorder.domain.SalesOrderHistory;
import com.preber.erpsales.salesorder.domain.SalesOrderLine;
import com.preber.erpsales.salesorder.domain.SalesOrderStatus;
import com.preber.erpsales.salesorder.domain.Urgency;
import com.preber.erpsales.salesorder.domain.repository.SalesOrderRepository;
import com.preber.erpsales.salesorder.infra.inventory.InventoryWarehouse;
import com.preber.erpsales.salesorder.infra.item.ItemInfo;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * 발주 요청 저장 구간 검증 (채번, 엔티티 생성, cascade 저장)
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnablePostgresTestContainer
@ImportAutoConfiguration(ErpQuerydslAutoConfiguration.class)
@Import({JpaAuditingConfig.class, SalesOrderCreator.class, SalesOrderNumberGenerator.class})
@ActiveProfiles("test")
class SalesOrderCreatorTest {

    private static final Instant REQUESTED_AT = Instant.parse("2026-12-14T01:00:00Z");
    private static final Actor REQUESTER = new Actor(20L, "이지점", "BRANCH_STAFF");
    private static final InventoryWarehouse BRANCH =
            new InventoryWarehouse(102L, "강남 지점", "BRANCH", 1L, "서울 창고", true);
    private static final InventoryWarehouse SUPPLY =
            new InventoryWarehouse(1L, "서울 창고", "HQ", null, null, true);
    private static final ItemInfo OIL_FILTER = new ItemInfo(214L, "EN-FLT-001", "오일필터", "EA", 12000L, true);
    private static final ItemInfo BRAKE_PAD = new ItemInfo(215L, "BR-PAD-002", "브레이크 패드", "SET", 45000L, true);
    private static final SalesOrderCreateContext CONTEXT = new SalesOrderCreateContext(
            BRANCH, SUPPLY, Map.of(214L, OIL_FILTER, 215L, BRAKE_PAD), REQUESTER, REQUESTED_AT);

    @Autowired
    private SalesOrderCreator creator;

    @Autowired
    private SalesOrderRepository salesOrderRepository;

    @Autowired
    private EntityManager entityManager;

    private static CreateSalesOrderRequest request(Urgency secondLineUrgency) {
        return new CreateSalesOrderRequest(LocalDate.of(2026, 12, 20), "주말 전 도착 부탁드립니다",
                List.of(new Line(215L, 2L, null), new Line(214L, 3L, secondLineUrgency)));
    }

    private SalesOrder reload(Long id) {
        entityManager.flush();
        entityManager.clear();
        return salesOrderRepository.findById(id).orElseThrow();
    }

    @Test
    @DisplayName("채번한 번호와 REQUESTED 상태, 창고와 요청자 스냅샷으로 저장한다")
    void savesWithNumberAndSnapshots() {
        SalesOrder found = reload(creator.create(request(null), CONTEXT).getId());

        assertThat(found.getOrderNumber()).isEqualTo("SO-2026-0001");
        assertThat(found.getStatus()).isEqualTo(SalesOrderStatus.REQUESTED);
        assertThat(found.getBranchWarehouseId()).isEqualTo(102L);
        assertThat(found.getBranchWarehouseName()).isEqualTo("강남 지점");
        assertThat(found.getShippingWarehouseId()).isEqualTo(1L);
        assertThat(found.getShippingWarehouseName()).isEqualTo("서울 창고");
        assertThat(found.getDesiredArrivalDate()).isEqualTo(LocalDate.of(2026, 12, 20));
        assertThat(found.getRequestMemo()).isEqualTo("주말 전 도착 부탁드립니다");
        assertThat(found.getRequestedByUserId()).isEqualTo(20L);
        assertThat(found.getRequestedByName()).isEqualTo("이지점");
        assertThat(found.getRequestedAt()).isEqualTo(REQUESTED_AT);
    }

    @Test
    @DisplayName("라인은 요청 순서대로 번호를 받고 부품 스냅샷(SKU, 품명, 단위, 단가)을 가진다")
    void savesLinesWithItemSnapshots() {
        SalesOrder found = reload(creator.create(request(null), CONTEXT).getId());

        assertThat(found.getUrgency()).isEqualTo(Urgency.NORMAL);
        assertThat(found.getLines())
                .extracting(SalesOrderLine::getLineNumber, SalesOrderLine::getItemId, SalesOrderLine::getItemSku,
                        SalesOrderLine::getItemName, SalesOrderLine::getUnit, SalesOrderLine::getQuantity,
                        SalesOrderLine::getUrgency)
                .containsExactly(
                        tuple(1, 215L, "BR-PAD-002", "브레이크 패드", "SET", 2L, Urgency.NORMAL),
                        tuple(2, 214L, "EN-FLT-001", "오일필터", "EA", 3L, Urgency.NORMAL));
        assertThat(found.getLines().get(0).getUnitPrice()).isEqualByComparingTo(new BigDecimal("45000"));
    }

    @Test
    @DisplayName("긴급 라인이 있으면 헤더는 URGENT")
    void marksUrgentHeader() {
        SalesOrder found = reload(creator.create(request(Urgency.URGENT), CONTEXT).getId());

        assertThat(found.getUrgency()).isEqualTo(Urgency.URGENT);
    }

    @Test
    @DisplayName("REQUEST 이력 1건이 요청자와 요청 시각으로 저장된다")
    void savesRequestHistory() {
        SalesOrder found = reload(creator.create(request(null), CONTEXT).getId());

        assertThat(found.getHistories())
                .extracting(SalesOrderHistory::getAction, SalesOrderHistory::getNewStatus,
                        SalesOrderHistory::getActorUserId, SalesOrderHistory::getActorRole,
                        SalesOrderHistory::getCreatedAt)
                .containsExactly(tuple(SalesOrderAction.REQUEST, SalesOrderStatus.REQUESTED,
                        20L, "BRANCH_STAFF", REQUESTED_AT));
    }

    @Test
    @DisplayName("연속으로 저장하면 번호가 1씩 오른다")
    void increasesNumber() {
        creator.create(request(null), CONTEXT);

        SalesOrder second = creator.create(request(null), CONTEXT);

        assertThat(second.getOrderNumber()).isEqualTo("SO-2026-0002");
    }
}
