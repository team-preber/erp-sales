package com.preber.erpsales.salesorder.application;

import com.preber.erpsales.global.security.SalesUser;
import com.preber.erpsales.global.time.BusinessTime;
import com.preber.erpsales.salesorder.api.dto.request.CancelSalesOrderRequest;
import com.preber.erpsales.salesorder.api.dto.request.RejectSalesOrderRequest;
import com.preber.erpsales.salesorder.api.dto.response.SalesOrderSummary;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderAction;
import com.preber.erpsales.salesorder.domain.SalesOrderActionPolicy;
import com.preber.erpsales.salesorder.domain.repository.SalesOrderRepository;
import com.preber.erpsales.salesorder.exception.SalesErrorCode;
import com.preber.erpsales.salesorder.exception.SalesException;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 발주 상태 변경 (SO-06 반려, SO-07 취소)
 * 검사 순서
 * 1. 요청 검증: 사유가 OTHER인데 메모가 없으면 400 MEMO_REQUIRED (형식 오류는 컨트롤러의 @Valid가 400 INVALID_INPUT_VALUE)
 * 2. 발주 조회: 없거나 볼 수 없으면(다른 지점) 404 SALES_ORDER_NOT_FOUND
 * 3. 권한: 역할과 소유 조건만 보고(상태 무관) 아니면 403 ACCESS_DENIED
 * 4. 버전: 요청 version과 다르면 409 VERSION_CONFLICT
 * 5. 상태 전이: 엔티티가 허용하지 않으면 409 INVALID_STATUS
 * 6. 커밋: 그사이 다른 요청이 바꿨으면 @Version 충돌로 409 VERSION_CONFLICT (SalesExceptionHandler)
 */
@Service
@RequiredArgsConstructor
@Transactional
public class SalesOrderCommandService {

    private final SalesOrderRepository salesOrderRepository;
    private final Clock clock;

    public SalesOrderSummary reject(Long salesOrderId, RejectSalesOrderRequest request, SalesUser user) {
        requireMemo(request.isMemoMissing());
        SalesOrder order = loadForChange(salesOrderId, request.version(), SalesOrderAction.REJECT, user);
        Instant now = clock.instant();
        order.reject(user.toActor(), request.reasonCode().name(), request.memo(), now);
        return SalesOrderSummary.from(order, user, BusinessTime.dateOf(now));
    }

    public SalesOrderSummary cancel(Long salesOrderId, CancelSalesOrderRequest request, SalesUser user) {
        requireMemo(request.isMemoMissing());
        SalesOrder order = loadForChange(salesOrderId, request.version(), SalesOrderAction.CANCEL, user);
        Instant now = clock.instant();
        order.cancel(user.toActor(), request.reasonCode().name(), request.memo(), now);
        return SalesOrderSummary.from(order, user, BusinessTime.dateOf(now));
    }

    private static void requireMemo(boolean memoMissing) {
        if (memoMissing) {
            throw new SalesException(SalesErrorCode.MEMO_REQUIRED);
        }
    }

    // 응답에 품목 수와 총 수량이 필요해 라인을 함께 읽는다 (SO-03과 같은 조회).
    private SalesOrder loadForChange(Long salesOrderId, Long version, SalesOrderAction action, SalesUser user) {
        SalesOrder order = salesOrderRepository.findWithLinesById(salesOrderId)
                .filter(found -> SalesOrderActionPolicy.canView(found, user))
                .orElseThrow(() -> new SalesException(SalesErrorCode.SALES_ORDER_NOT_FOUND));
        if (!SalesOrderActionPolicy.isPermitted(action, order, user)) {
            throw new AccessDeniedException("발주 " + action + " 권한이 없습니다.");
        }
        if (!Objects.equals(order.getVersion(), version)) {
            throw new SalesException(SalesErrorCode.VERSION_CONFLICT);
        }
        return order;
    }
}
