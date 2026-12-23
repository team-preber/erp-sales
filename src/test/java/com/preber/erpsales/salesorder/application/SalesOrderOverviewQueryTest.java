package com.preber.erpsales.salesorder.application;

import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.BRANCH_MANAGER;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.BRANCH_STAFF;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.HQ_MANAGER;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.line;
import static org.assertj.core.api.Assertions.assertThat;

import com.preber.erpcommon.querydsl.autoconfigure.ErpQuerydslAutoConfiguration;
import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpsales.global.config.JpaAuditingConfig;
import com.preber.erpsales.global.security.SalesUser;
import com.preber.erpsales.global.time.BusinessTime;
import com.preber.erpsales.salesorder.api.dto.response.SalesOrderOverview;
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
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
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
 * 발주 현황(SO-02) 집계를 실제 PostgreSQL에서 확인한다.
 * 지금은 서울 2026-12-16 12:00, 최근 30일은 [서울 11-17 00:00, 지금]
 * - A: 강남 REQUESTED 일반, 희망 12-20
 * - B: 강남 REQUESTED 긴급, 희망 12-15 (지연)
 * - C: 강남 REQUESTED 일반, 희망 12-16 (오늘, 지연 아님)
 * - D: 강남 APPROVED, 희망 12-10 (지연)
 * - E: 강남 APPROVED, 희망 12-17
 * - F: 강남 RECEIVED, 도착 확인 11-17 00:00 (30일 경계, 포함)
 * - G: 강남 RECEIVED, 도착 확인 11-16 23:59:59 (제외)
 * - H: 강남 REJECTED, 반려 11-17 00:00 (포함)
 * - I: 강남 CANCELED, 취소 11-16 23:59:59 (제외)
 * - J: 강남 CANCELED, 취소 12-15 (포함)
 * - K: 잠실 REQUESTED 긴급, 희망 12-01 (지연)
 */
@DataJpaTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnablePostgresTestContainer
@ImportAutoConfiguration(ErpQuerydslAutoConfiguration.class)
@Import({JpaAuditingConfig.class, SalesOrderQueryService.class, SalesOrderOverviewQueryTest.FixedClockConfig.class})
@ActiveProfiles("test")
class SalesOrderOverviewQueryTest {

    private static final Long GANGNAM = 2L;
    private static final Long JAMSIL = 3L;
    private static final Instant RECENT_FROM = seoul(11, 17);
    private static final SalesUser HQ_STAFF = new SalesUser(11L, "정본사", "HQ_STAFF", null);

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

    private static Instant seoul(int month, int day) {
        return BusinessTime.startOf(LocalDate.of(2026, month, day));
    }

    private SalesOrder order(Long branchId, int desiredMonth, int desiredDay, Urgency urgency) {
        sequence++;
        return SalesOrder.builder()
                .orderNumber("SO-2026-%04d".formatted(sequence))
                .branchWarehouseId(branchId)
                .branchWarehouseName("지점 " + branchId)
                .shippingWarehouseId(1L)
                .shippingWarehouseName("본사 중앙창고")
                .desiredArrivalDate(LocalDate.of(2026, desiredMonth, desiredDay))
                .requester(BRANCH_STAFF)
                .requestedAt(seoul(11, 1))
                .lines(List.of(line(100L, urgency)))
                .build();
    }

    private SalesOrder approved(int desiredMonth, int desiredDay) {
        SalesOrder order = order(GANGNAM, desiredMonth, desiredDay, Urgency.NORMAL);
        order.approve(HQ_MANAGER, seoul(11, 2));
        return order;
    }

    private SalesOrder received(Instant receivedAt) {
        SalesOrder order = approved(11, 10);
        order.receive(BRANCH_MANAGER, LocalDate.of(2026, 11, 10), null, receivedAt);
        return order;
    }

    @BeforeEach
    void setUp() {
        SalesOrder rejected = order(GANGNAM, 11, 20, Urgency.NORMAL);
        rejected.reject(HQ_MANAGER, "OUT_OF_STOCK", null, RECENT_FROM);
        SalesOrder canceledOld = order(GANGNAM, 11, 20, Urgency.NORMAL);
        canceledOld.cancel(BRANCH_STAFF, "CHANGED_PLAN", null, RECENT_FROM.minusSeconds(1));
        SalesOrder canceledRecent = order(GANGNAM, 12, 20, Urgency.NORMAL);
        canceledRecent.cancel(BRANCH_STAFF, "CHANGED_PLAN", null, seoul(12, 15));

        salesOrderRepository.saveAll(List.of(
                order(GANGNAM, 12, 20, Urgency.NORMAL),
                order(GANGNAM, 12, 15, Urgency.URGENT),
                order(GANGNAM, 12, 16, Urgency.NORMAL),
                approved(12, 10),
                approved(12, 17),
                received(RECENT_FROM),
                received(RECENT_FROM.minusSeconds(1)),
                rejected,
                canceledOld,
                canceledRecent,
                order(JAMSIL, 12, 1, Urgency.URGENT)));
        entityManager.flush();
        entityManager.clear();
    }

    @Test
    @DisplayName("본사 역할이 지점을 고르지 않으면 전체 지점을 집계한다")
    void countsAllBranches() {
        SalesOrderOverview overview = salesOrderQueryService.getOverview(null, HQ_STAFF);

        assertThat(overview).isEqualTo(new SalesOrderOverview(6L, 4L, 2L, 2L, 1L, 3L, 1L, 2L));
    }

    @Test
    @DisplayName("본사 역할이 지점을 고르면 그 지점만 집계한다")
    void countsSelectedBranch() {
        assertThat(salesOrderQueryService.getOverview(GANGNAM, HQ_STAFF))
                .isEqualTo(new SalesOrderOverview(5L, 3L, 1L, 2L, 1L, 2L, 1L, 2L));
        assertThat(salesOrderQueryService.getOverview(JAMSIL, HQ_STAFF))
                .isEqualTo(new SalesOrderOverview(1L, 1L, 1L, 0L, 0L, 1L, 0L, 0L));
    }

    @Test
    @DisplayName("지점 역할은 보낸 지점을 무시하고 본인 지점만 집계한다")
    void fixesBranchForBranchRole() {
        SalesOrderOverview overview = salesOrderQueryService.getOverview(
                JAMSIL, new SalesUser(21L, "박지점", "BRANCH_MANAGER", GANGNAM));

        assertThat(overview).isEqualTo(new SalesOrderOverview(5L, 3L, 1L, 2L, 1L, 2L, 1L, 2L));
    }

    @Test
    @DisplayName("발주가 없는 지점은 모두 0이다")
    void returnsZerosForEmptyBranch() {
        assertThat(salesOrderQueryService.getOverview(99L, HQ_STAFF))
                .isEqualTo(new SalesOrderOverview(0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L));
    }

    @Test
    @DisplayName("처리 중인 발주는 처리 전 상태와 함께 세어 집계가 달라지지 않는다")
    void countsInProgressWithPreviousStatus() {
        SalesOrderOverview before = salesOrderQueryService.getOverview(null, HQ_STAFF);
        for (SalesOrder order : salesOrderRepository.findAll()) {
            if (order.getStatus() == SalesOrderStatus.REQUESTED) {
                order.startApproval();
            } else if (order.getStatus() == SalesOrderStatus.APPROVED) {
                order.startReceiving();
            }
        }
        entityManager.flush();
        entityManager.clear();

        assertThat(salesOrderQueryService.getOverview(null, HQ_STAFF)).isEqualTo(before);
    }

    @Test
    @DisplayName("집계는 쿼리 1번이다")
    void runsOneQuery() {
        Statistics statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        statistics.clear();

        salesOrderQueryService.getOverview(null, HQ_STAFF);

        assertThat(statistics.getPrepareStatementCount()).isEqualTo(1);
    }
}
