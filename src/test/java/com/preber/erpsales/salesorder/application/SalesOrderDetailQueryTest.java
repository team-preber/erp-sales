package com.preber.erpsales.salesorder.application;

import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.APPROVED_AT;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.ARRIVAL_DATE;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.BRANCH_MANAGER;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.HQ_MANAGER;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.RECEIVED_AT;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.line;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.requested;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.preber.erpcommon.querydsl.autoconfigure.ErpQuerydslAutoConfiguration;
import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpsales.global.config.JpaAuditingConfig;
import com.preber.erpsales.global.security.SalesUser;
import com.preber.erpsales.salesorder.api.dto.response.SalesOrderDetail;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderAction;
import com.preber.erpsales.salesorder.domain.Urgency;
import com.preber.erpsales.salesorder.domain.repository.SalesOrderRepository;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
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
 * 발주 상세(SO-03)를 실제 PostgreSQL에서 읽어 라인, 이력 순서와 쿼리 수를 확인한다.
 */
@DataJpaTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnablePostgresTestContainer
@ImportAutoConfiguration(ErpQuerydslAutoConfiguration.class)
@Import({JpaAuditingConfig.class, SalesOrderQueryService.class, SalesOrderDetailQueryTest.FixedClockConfig.class})
@ActiveProfiles("test")
class SalesOrderDetailQueryTest {

    private static final SalesUser HQ_STAFF = new SalesUser(11L, "정본사", "HQ_STAFF", null);

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        Clock clock() {
            return Clock.fixed(Instant.parse("2026-12-16T00:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired
    private SalesOrderQueryService salesOrderQueryService;

    @Autowired
    private SalesOrderRepository salesOrderRepository;

    @Autowired
    private EntityManager entityManager;

    // 라인 3개(입력 순서 300, 100, 200)와 이력 3건(REQUEST, APPROVE, RECEIVE)인 도착 완료 발주
    private Long savedReceivedOrder() {
        SalesOrder order = requested(List.of(
                line(300L, Urgency.NORMAL), line(100L, Urgency.URGENT), line(200L, Urgency.NORMAL)));
        order.approve(HQ_MANAGER, APPROVED_AT);
        order.receive(BRANCH_MANAGER, ARRIVAL_DATE, "박스 1개 파손", RECEIVED_AT);
        Long id = salesOrderRepository.save(order).getId();
        entityManager.flush();
        entityManager.clear();
        return id;
    }

    @Test
    @DisplayName("라인은 라인 번호 순, 이력은 기록 순으로 내려준다")
    void ordersLinesAndHistories() {
        Long id = savedReceivedOrder();

        SalesOrderDetail detail = salesOrderQueryService.getDetail(id, HQ_STAFF);

        assertThat(detail.lines()).extracting(SalesOrderDetail.Line::lineNumber, SalesOrderDetail.Line::itemId)
                .containsExactly(
                        tuple(1, 300L),
                        tuple(2, 100L),
                        tuple(3, 200L));
        assertThat(detail.histories()).extracting(SalesOrderDetail.History::action)
                .containsExactly(SalesOrderAction.REQUEST, SalesOrderAction.APPROVE, SalesOrderAction.RECEIVE);
        assertThat(detail.lineCount()).isEqualTo(3);
        assertThat(detail.totalQuantity()).isEqualTo(9L);
        // 승인과 도착 확인을 저장 전에 마쳐 INSERT 한 번으로 저장했으므로 버전은 0
        assertThat(detail.version()).isZero();
        assertThat(detail.arrivalMemo()).isEqualTo("박스 1개 파손");
    }

    @Test
    @DisplayName("발주와 라인 1번, 이력 1번으로 총 2번 조회한다")
    void readsWithTwoQueries() {
        Long id = savedReceivedOrder();
        Statistics statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        statistics.clear();

        SalesOrderDetail detail = salesOrderQueryService.getDetail(id, HQ_STAFF);

        assertThat(detail.lines()).hasSize(3);
        assertThat(detail.histories()).hasSize(3);
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(2);
    }
}
