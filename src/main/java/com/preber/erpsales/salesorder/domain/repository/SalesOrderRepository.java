package com.preber.erpsales.salesorder.domain.repository;

import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderStatus;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SalesOrderRepository extends JpaRepository<SalesOrder, Long>, SalesOrderRepositoryCustom {

    Optional<SalesOrder> findByOrderNumber(String orderNumber);

    // 상세(SO-03): 라인을 함께 읽는다. 이력은 두 번째 컬렉션이라 fetch join하지 않고 지연 로딩으로 따로 읽는다.
    @Query("select o from SalesOrder o join fetch o.lines where o.id = :id")
    Optional<SalesOrder> findWithLinesById(@Param("id") Long id);

    // 처리 대기(DA-02): 오래 기다린 발주부터. 요청 시각이 같으면 먼저 등록된 발주가 앞이다.
    @Query(value = "select o from SalesOrder o where o.status = :status order by o.requestedAt asc, o.id asc",
            countQuery = "select count(o) from SalesOrder o where o.status = :status")
    Page<SalesOrder> findOldestByStatus(@Param("status") SalesOrderStatus status, Pageable pageable);

    // 장기 대기(DA-02): 도착 희망일이 오늘보다 이전인 발주를 희망일이 이른 순서로
    @Query(value = """
            select o from SalesOrder o
            where o.status = :status and o.desiredArrivalDate < :today
            order by o.desiredArrivalDate asc, o.requestedAt asc, o.id asc
            """,
            countQuery = """
            select count(o) from SalesOrder o
            where o.status = :status and o.desiredArrivalDate < :today
            """)
    Page<SalesOrder> findOverdueByStatus(
            @Param("status") SalesOrderStatus status, @Param("today") LocalDate today, Pageable pageable);
}
