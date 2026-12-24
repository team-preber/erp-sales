package com.preber.erpsales.salesorder.domain.repository;

import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.APPROVED_AT;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.ARRIVAL_DATE;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.BRANCH_MANAGER;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.HQ_MANAGER;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.RECEIVED_AT;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.inStatus;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.line;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.requested;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.preber.erpcommon.querydsl.autoconfigure.ErpQuerydslAutoConfiguration;
import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpsales.global.config.JpaAuditingConfig;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderAction;
import com.preber.erpsales.salesorder.domain.SalesOrderHistory;
import com.preber.erpsales.salesorder.domain.SalesOrderLine;
import com.preber.erpsales.salesorder.domain.SalesOrderStatus;
import com.preber.erpsales.salesorder.domain.Urgency;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * 지점 발주 저장, 조회와 cascade 검증
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnablePostgresTestContainer
@ImportAutoConfiguration(ErpQuerydslAutoConfiguration.class)
@Import(JpaAuditingConfig.class)
@ActiveProfiles("test")
class SalesOrderRepositoryTest {

    @Autowired
    private SalesOrderRepository salesOrderRepository;

    @Autowired
    private EntityManager entityManager;

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    @Test
    @DisplayName("발주를 저장하면 라인과 REQUEST 이력이 함께 저장되고, 다시 읽으면 라인 번호 순서다")
    void savesLinesAndHistoryByCascade() {
        SalesOrder salesOrder = requested(List.of(
                line(300L, Urgency.NORMAL), line(100L, Urgency.URGENT), line(200L, Urgency.NORMAL)));
        Long id = salesOrderRepository.save(salesOrder).getId();
        flushAndClear();

        SalesOrder found = salesOrderRepository.findById(id).orElseThrow();

        assertThat(found.getUrgency()).isEqualTo(Urgency.URGENT);
        assertThat(found.getVersion()).isZero();
        assertThat(found.getCreatedAt()).isNotNull();
        assertThat(found.getUpdatedAt()).isNotNull();
        assertThat(found.getLines())
                .extracting(SalesOrderLine::getLineNumber, SalesOrderLine::getItemId)
                .containsExactly(tuple(1, 300L), tuple(2, 100L), tuple(3, 200L));
        assertThat(found.getHistories())
                .extracting(SalesOrderHistory::getAction, SalesOrderHistory::getNewStatus)
                .containsExactly(tuple(SalesOrderAction.REQUEST, SalesOrderStatus.REQUESTED));
    }

    @Test
    @DisplayName("발주 번호로 발주를 찾는다")
    void findsByOrderNumber() {
        salesOrderRepository.save(requested());
        flushAndClear();

        Optional<SalesOrder> found = salesOrderRepository.findByOrderNumber("SO-2026-0001");
        Optional<SalesOrder> notFound = salesOrderRepository.findByOrderNumber("SO-2026-9999");

        assertThat(found).isPresent();
        assertThat(found.get().getBranchWarehouseName()).isEqualTo("강남지점");
        assertThat(notFound).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(SalesOrderStatus.class)
    @DisplayName("모든 상태의 발주를 저장하고 다시 읽을 수 있다 (DB CHECK 제약과 enum 일치)")
    void savesEveryStatus(SalesOrderStatus status) {
        Long id = salesOrderRepository.save(inStatus(status)).getId();
        flushAndClear();

        assertThat(salesOrderRepository.findById(id).orElseThrow().getStatus()).isEqualTo(status);
    }

    @Test
    @DisplayName("승인과 도착 확인 후 flush하면 이력이 추가로 저장되고 버전이 오른다")
    void savesHistoriesAddedByTransitions() {
        Long id = salesOrderRepository.save(requested()).getId();
        flushAndClear();

        SalesOrder approved = salesOrderRepository.findById(id).orElseThrow();
        approved.approve(HQ_MANAGER, APPROVED_AT);
        flushAndClear();

        SalesOrder received = salesOrderRepository.findById(id).orElseThrow();
        received.receive(BRANCH_MANAGER, ARRIVAL_DATE, "이상 없음", RECEIVED_AT);
        flushAndClear();

        SalesOrder found = salesOrderRepository.findById(id).orElseThrow();
        assertThat(found.getStatus()).isEqualTo(SalesOrderStatus.RECEIVED);
        assertThat(found.getVersion()).isEqualTo(2L);
        assertThat(found.getApprovedByUserId()).isEqualTo(HQ_MANAGER.userId());
        assertThat(found.getReceivedByUserId()).isEqualTo(BRANCH_MANAGER.userId());
        assertThat(found.getHistories())
                .extracting(SalesOrderHistory::getAction, SalesOrderHistory::getActorUserId,
                        SalesOrderHistory::getCreatedAt)
                .containsExactly(
                        tuple(SalesOrderAction.REQUEST, 20L, found.getRequestedAt()),
                        tuple(SalesOrderAction.APPROVE, HQ_MANAGER.userId(), APPROVED_AT),
                        tuple(SalesOrderAction.RECEIVE, BRANCH_MANAGER.userId(), RECEIVED_AT));
    }
}
