package com.preber.erpsales.salesorder.application;

import com.preber.erpsales.salesorder.api.dto.request.CreateSalesOrderRequest;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.repository.SalesOrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 발주 요청 저장 (트랜잭션 구간)
 * 외부 조회와 검증이 끝난 뒤에만 호출해, 채번 행 잠금과 DB 커넥션을 짧게 잡는다.
 * SalesOrderCreateService 안에서 호출하면 프록시를 거치지 않아 @Transactional이 무시되므로 별도 빈으로 둔다.
 */
@Component
@RequiredArgsConstructor
public class SalesOrderCreator {

    private final SalesOrderNumberGenerator numberGenerator;
    private final SalesOrderRepository salesOrderRepository;

    @Transactional
    public SalesOrder create(CreateSalesOrderRequest request, SalesOrderCreateContext context) {
        String orderNumber = numberGenerator.generate(context.requestedAt());
        return salesOrderRepository.save(request.toEntity(orderNumber, context));
    }
}
