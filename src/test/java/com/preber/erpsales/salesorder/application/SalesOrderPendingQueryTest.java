package com.preber.erpsales.salesorder.application;

import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.BRANCH_STAFF;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.HQ_MANAGER;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.line;
import static org.assertj.core.api.Assertions.assertThat;

import com.preber.erpcommon.querydsl.autoconfigure.ErpQuerydslAutoConfiguration;
import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpsales.global.config.JpaAuditingConfig;
import com.preber.erpsales.global.time.BusinessTime;
import com.preber.erpsales.salesorder.api.dto.request.PendingSalesOrderType;
import com.preber.erpsales.salesorder.api.dto.response.PendingSalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderStatus;
import com.preber.erpsales.salesorder.domain.Urgency;
import com.preber.erpsales.salesorder.domain.repository.SalesOrderRepository;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * 처리 대기 발주(DA-02)를 실제 PostgreSQL에서 확인한다.
 * 지금은 서울 2026-12-16 12:00이다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnablePostgresTestContainer
@ImportAutoConfiguration(ErpQuerydslAutoConfiguration.class)
@Import({JpaAuditingConfig.class, SalesOrderQueryService.class, SalesOrderPendingQueryTest.FixedClockConfig.class})
@ActiveProfiles("test")
class SalesOrderPendingQueryTest {

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        Clock clock() {
            return Clock.fixed(Instant.parse("2026-12-16T03:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired
    private SalesOrderQueryService salesOrderQueryService;

    @Autowired
    private SalesOrderRepository salesOrderRepository;

    @Autowired
    private EntityManager entityManager;

    private int sequence;

    private static Instant seoul(int month, int day, int hour) {
        return BusinessTime.startOf(LocalDate.of(2026, month, day)).plusSeconds(hour * 3600L);
    }

    private SalesOrder requested(String orderNumber, Instant requestedAt, LocalDate desiredArrivalDate) {
        sequence++;
        return SalesOrder.builder()
                .orderNumber(orderNumber)
                .branchWarehouseId(2L)
                .branchWarehouseName("서울 강남지점")
                .shippingWarehouseId(1L)
                .shippingWarehouseName("본사 중앙창고")
                .desiredArrivalDate(desiredArrivalDate)
                .requester(BRANCH_STAFF)
                .requestedAt(requestedAt)
                .lines(List.of(line(100L + sequence, Urgency.NORMAL)))
                .build();
    }

    private SalesOrder approved(String orderNumber, Instant requestedAt, LocalDate desiredArrivalDate) {
        SalesOrder order = requested(orderNumber, requestedAt, desiredArrivalDate);
        order.approve(HQ_MANAGER, requestedAt.plusSeconds(60));
        return order;
    }

    private void saveAll(SalesOrder... orders) {
        salesOrderRepository.saveAll(List.of(orders));
        entityManager.flush();
        entityManager.clear();
    }

    private List<String> orderNumbers(PendingSalesOrderType type) {
        return salesOrderQueryService.getPendingOrders(type).stream().map(PendingSalesOrder::orderNumber).toList();
    }

    @Test
    @DisplayName("승인 대기는 요청 상태만 오래 기다린 순서로 5건까지, 요청일 제한 없이 고른다")
    void requestedOldestFirst() {
        LocalDate desired = LocalDate.of(2026, 12, 30);
        SalesOrder rejected = requested("SO-R", BusinessTime.startOf(LocalDate.of(2024, 1, 1)), desired);
        rejected.reject(HQ_MANAGER, "OUT_OF_STOCK", null, BusinessTime.startOf(LocalDate.of(2024, 1, 2)));
        saveAll(
                requested("SO-6", seoul(12, 15, 9), desired),
                requested("SO-1", BusinessTime.startOf(LocalDate.of(2025, 1, 1)), desired),
                requested("SO-3", seoul(12, 1, 9), desired),
                requested("SO-2", seoul(6, 1, 9), desired),
                requested("SO-5", seoul(12, 10, 9), desired),
                requested("SO-4", seoul(12, 5, 9), desired),
                approved("SO-A", BusinessTime.startOf(LocalDate.of(2024, 1, 1)), desired),
                rejected);

        assertThat(orderNumbers(PendingSalesOrderType.REQUESTED)).containsExactly("SO-1", "SO-2", "SO-3", "SO-4", "SO-5");
    }

    @Test
    @DisplayName("요청 시각이 같으면 먼저 등록된 발주가 앞이다")
    void requestedTieBreaksById() {
        Instant same = seoul(12, 1, 9);
        LocalDate desired = LocalDate.of(2026, 12, 30);
        saveAll(requested("SO-FIRST", same, desired), requested("SO-SECOND", same, desired));

        assertThat(orderNumbers(PendingSalesOrderType.REQUESTED)).containsExactly("SO-FIRST", "SO-SECOND");
    }

    @Test
    @DisplayName("장기 대기는 승인 상태이고 도착 희망일이 오늘 이전인 발주만 희망일이 이른 순서로 고른다")
    void overdueApprovedOnly() {
        Instant at = seoul(11, 1, 9);
        saveAll(
                approved("SO-TODAY", at, LocalDate.of(2026, 12, 16)),
                approved("SO-FUTURE", at, LocalDate.of(2026, 12, 17)),
                approved("SO-D2", at, LocalDate.of(2026, 12, 15)),
                approved("SO-D1", at, LocalDate.of(2025, 1, 1)),
                requested("SO-REQ", at, LocalDate.of(2026, 10, 1)));

        assertThat(orderNumbers(PendingSalesOrderType.OVERDUE)).containsExactly("SO-D1", "SO-D2");
    }

    @Test
    @DisplayName("장기 대기도 5건까지이고 희망일이 같으면 오래 기다린 발주가 앞이다")
    void overdueLimitAndTieBreak() {
        LocalDate desired = LocalDate.of(2026, 12, 1);
        saveAll(
                approved("SO-6", seoul(11, 6, 9), desired),
                approved("SO-2", seoul(11, 2, 9), desired),
                approved("SO-1", seoul(11, 1, 9), desired),
                approved("SO-4", seoul(11, 4, 9), desired),
                approved("SO-3", seoul(11, 3, 9), desired),
                approved("SO-5", seoul(11, 5, 9), desired));

        assertThat(orderNumbers(PendingSalesOrderType.OVERDUE)).containsExactly("SO-1", "SO-2", "SO-3", "SO-4", "SO-5");
    }

    @Test
    @DisplayName("응답은 상세 진입과 대기 일수 계산에 필요한 값을 담는다")
    void mapsResponseFields() {
        Instant requestedAt = seoul(12, 1, 9);
        saveAll(requested("SO-2026-0004", requestedAt, LocalDate.of(2026, 12, 20)));

        PendingSalesOrder response = salesOrderQueryService.getPendingOrders(PendingSalesOrderType.REQUESTED).getFirst();

        assertThat(response.id()).isNotNull();
        assertThat(response).usingRecursiveComparison().ignoringFields("id").isEqualTo(new PendingSalesOrder(
                null, "SO-2026-0004", "서울 강남지점", SalesOrderStatus.REQUESTED, requestedAt,
                LocalDate.of(2026, 12, 20)));
    }

    @Test
    @DisplayName("대기 발주가 없으면 빈 목록이다")
    void returnsEmptyList() {
        assertThat(salesOrderQueryService.getPendingOrders(PendingSalesOrderType.OVERDUE)).isEmpty();
    }
}
