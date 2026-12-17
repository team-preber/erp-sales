package com.preber.erpsales.salesorder.domain.repository;

import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.APPROVED_AT;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.BRANCH_STAFF;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.HQ_MANAGER;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.requested;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.preber.erpcommon.querydsl.autoconfigure.ErpQuerydslAutoConfiguration;
import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpsales.global.config.JpaAuditingConfig;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 같은 발주를 두 트랜잭션이 동시에 바꾸면 나중 커밋이 낙관적 락으로 실패하는지 검증
 * 실제 커밋이 필요해 테스트 트랜잭션을 쓰지 않고, 데이터는 테스트마다 정리한다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnablePostgresTestContainer
@ImportAutoConfiguration(ErpQuerydslAutoConfiguration.class)
@Import(JpaAuditingConfig.class)
@ActiveProfiles("test")
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class SalesOrderOptimisticLockTest {

    @Autowired
    private SalesOrderRepository salesOrderRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transaction;
    private TransactionTemplate newTransaction;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);
        newTransaction = new TransactionTemplate(transactionManager);
        newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @AfterEach
    void tearDown() {
        salesOrderRepository.deleteAll();
    }

    @Test
    @DisplayName("먼저 읽은 발주를 다른 트랜잭션이 바꾼 뒤 승인하면 낙관적 락 예외가 난다")
    void failsOnStaleVersion() {
        Long id = transaction.execute(status -> salesOrderRepository.save(requested()).getId());

        Throwable thrown = catchThrowable(() -> transaction.executeWithoutResult(status -> {
            SalesOrder stale = salesOrderRepository.findById(id).orElseThrow();

            // 다른 사용자가 먼저 취소하고 커밋
            newTransaction.executeWithoutResult(inner -> salesOrderRepository.findById(id).orElseThrow()
                    .cancel(BRANCH_STAFF, "CHANGED_PLAN", null, APPROVED_AT));

            // 이미 읽어 둔 REQUESTED 상태로 승인 시도, 커밋 시점에 버전 불일치
            stale.approve(HQ_MANAGER, APPROVED_AT);
        }));

        assertThat(thrown).isInstanceOf(ObjectOptimisticLockingFailureException.class);
        SalesOrder found = transaction.execute(status -> salesOrderRepository.findById(id).orElseThrow());
        assertThat(found.getStatus()).isEqualTo(SalesOrderStatus.CANCELED);
        assertThat(found.getVersion()).isEqualTo(1L);
    }
}
