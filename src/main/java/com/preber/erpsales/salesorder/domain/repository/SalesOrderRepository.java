package com.preber.erpsales.salesorder.domain.repository;

import com.preber.erpsales.salesorder.domain.SalesOrder;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SalesOrderRepository extends JpaRepository<SalesOrder, Long>, SalesOrderRepositoryCustom {

    Optional<SalesOrder> findByOrderNumber(String orderNumber);

    // 상세(SO-03): 라인을 함께 읽는다. 이력은 두 번째 컬렉션이라 fetch join하지 않고 지연 로딩으로 따로 읽는다.
    @Query("select o from SalesOrder o join fetch o.lines where o.id = :id")
    Optional<SalesOrder> findWithLinesById(@Param("id") Long id);
}
